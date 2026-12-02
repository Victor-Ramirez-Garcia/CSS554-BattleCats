package battlecats;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.GameActionExceptionType;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;
import battlecode.common.Team;
import battlecode.common.UnitType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Public protocol scenarios with real visibility and the engine's king-only write restriction. */
public class KingSignalTest {
  private static final MapLocation HOME = new MapLocation(7, 10);

  @Test
  public void readerPausedBetweenSharedReadsRejectsTheCrossRoundSnapshot() throws Exception {
    for (int pauseAfter = 1; pauseAfter <= 3; pauseAfter++) {
      int[] shared = publishHome(HOME, 100);
      World worker = new World(UnitType.BABY_RAT, shared);
      worker.pauseAfterReads = pauseAfter;

      assertNull("Paused after shared read " + pauseAfter, KingSignal.read(worker.rc));

      // A later complete publication can be used on the worker's next attempt.
      shared[2] = worker.round / 2 + 1;
      assertEquals(new MapLocation(6, 11), KingSignal.read(worker.rc));
    }
  }

  @Test
  public void readerPausedDuringLocalValidationRejectsTheCrossRoundSnapshot() throws Exception {
    MapLocation visibleHome = new MapLocation(12, 10);
    World worker = new World(UnitType.BABY_RAT, publishHome(visibleHome, 100));
    worker.robots.add(robot(Team.A, UnitType.RAT_KING, visibleHome));
    worker.pauseDuringSensing = true;

    assertNull(KingSignal.read(worker.rc));
  }

  @Test
  public void freshBroadcastGuidesAWorkerWhoseKingIsBehindItsVision() throws Exception {
    int[] shared = publishHome(HOME, 100);
    World worker = new World(UnitType.BABY_RAT, shared);
    assertFalse(worker.visible(HOME));

    assertEquals(HOME, KingSignal.read(worker.rc));

    assertEquals("Reading a remote home must not attempt local sensing", 0, worker.senseCalls);
    assertEquals("Baby Rats may read shared memory but must never write it", 0, worker.writes);
  }

  @Test
  public void unpublishedMemoryDoesNotInventAHomeAtTheMapOrigin() throws Exception {
    World worker = new World(UnitType.BABY_RAT, new int[GameConstants.SHARED_ARRAY_SIZE]);

    assertNull(KingSignal.read(worker.rc));

    assertEquals(0, worker.senseCalls);
    assertEquals(0, worker.writes);
  }

  @Test
  public void acceptsTheFreshnessBoundaryAndRejectsTheNextRound() throws Exception {
    for (int age = 0; age <= 4; age++) {
      World worker = new World(UnitType.BABY_RAT, publishHome(HOME, 100));
      worker.round = 100 + age;

      MapLocation actual = KingSignal.read(worker.rc);

      assertEquals("Age in decoded rounds=" + age, age <= 3 ? HOME : null, actual);
    }
  }

  @Test
  public void oddRoundPublicationUsesItsTwoRoundBucketForFreshness() throws Exception {
    int[] shared = publishHome(HOME, 101);
    World worker = new World(UnitType.BABY_RAT, shared);
    worker.round = 103;
    assertEquals(HOME, KingSignal.read(worker.rc));

    worker.round = 104;

    assertNull("A stamp for round 101 decodes to round 100 and is now stale",
        KingSignal.read(worker.rc));
  }

  @Test
  public void rejectsATimestampFromAFutureBucket() throws Exception {
    World worker = new World(UnitType.BABY_RAT, publishHome(HOME, 104));
    worker.round = 103;

    assertNull(KingSignal.read(worker.rc));

    assertEquals(0, worker.senseCalls);
  }

  @Test
  public void timestampsRemainLegalAcrossTheSharedValueAndGameRoundBoundaries() throws Exception {
    int[] rounds = {0, 1, 1023, 1024, 1999, 2000};
    for (int round : rounds) {
      int[] shared = publishHome(HOME, round);
      assertTrue("A published stamp must differ from the unpublished marker", shared[2] > 0);
      for (int slot = 0; slot < 3; slot++) {
        assertTrue("Shared value must remain legal at round " + round,
            shared[slot] >= 0 && shared[slot] <= GameConstants.COMM_ARRAY_MAX_VALUE);
      }
      World worker = new World(UnitType.BABY_RAT, shared);
      worker.round = round;

      assertEquals("Round " + round, HOME, KingSignal.read(worker.rc));
    }
  }

  @Test
  public void rejectsCoordinatesBeyondEitherMapDimensionBeforeTryingToSense() throws Exception {
    MapLocation[] invalidHomes = {
      new MapLocation(24, 10), new MapLocation(7, 24), new MapLocation(1023, 1023)
    };
    for (MapLocation home : invalidHomes) {
      int[] shared = publishHome(HOME, 100);
      // These values are legal shared memory, but cannot identify a tile on this 24-by-24 map.
      shared[0] = home.x;
      shared[1] = home.y;
      World worker = new World(UnitType.BABY_RAT, shared);

      assertNull("Out-of-map home " + home, KingSignal.read(worker.rc));

      assertEquals(0, worker.senseCalls);
    }
  }

  @Test
  public void visibleFriendlyKingSuppliesItsCurrentCenterWhenTheBroadcastTouchesItsEdge()
      throws Exception {
    MapLocation oldCenter = new MapLocation(12, 10);
    MapLocation currentCenter = new MapLocation(12, 11);
    World worker = new World(UnitType.BABY_RAT, publishHome(oldCenter, 100));
    worker.robots.add(robot(Team.A, UnitType.RAT_KING, currentCenter));
    assertTrue(worker.visible(oldCenter));

    assertEquals(currentCenter, KingSignal.read(worker.rc));

    assertEquals(1, worker.senseCalls);
    assertEquals(0, worker.writes);
  }

  @Test
  public void rejectsAVisibleEmptyEnemyOrNonKingTileInsteadOfTrustingTheBroadcast()
      throws Exception {
    MapLocation visibleHome = new MapLocation(12, 10);
    RobotInfo[] occupants = {
      null,
      robot(Team.B, UnitType.RAT_KING, visibleHome),
      robot(Team.A, UnitType.BABY_RAT, visibleHome)
    };
    for (RobotInfo occupant : occupants) {
      World worker = new World(UnitType.BABY_RAT, publishHome(visibleHome, 100));
      if (occupant != null) {
        worker.robots.add(occupant);
      }

      assertNull(KingSignal.read(worker.rc));

      assertEquals(1, worker.senseCalls);
      assertEquals(0, worker.writes);
    }
  }

  @Test
  public void interruptedPublicationNeverExposesMixedCoordinates() throws Exception {
    for (int failAfter = 0; failAfter <= 3; failAfter++) {
      int[] shared = publishHome(HOME, 100);
      World king = new World(UnitType.RAT_KING, shared);
      king.location = new MapLocation(6, 11);
      king.round = 101;
      king.failAfter = failAfter;

      try {
        KingSignal.publish(king.rc);
        fail("Expected an interrupted publication after " + failAfter + " writes");
      } catch (GameActionException expected) {
        assertEquals(GameActionExceptionType.CANT_DO_THAT, expected.getType());
      }

      World worker = new World(UnitType.BABY_RAT, shared);
      worker.round = 102;
      // Before any write the old complete message is valid; every partial update is unpublished.
      assertEquals("Interrupted after " + failAfter + " writes",
          failAfter == 0 ? HOME : null, KingSignal.read(worker.rc));

      king.failAfter = Integer.MAX_VALUE;
      king.round = 102;
      KingSignal.publish(king.rc);
      assertEquals("A later complete publication must recover", king.location,
          KingSignal.read(worker.rc));
    }
  }

  @Test
  public void readReturnsNearestFreshKingAcrossMultiplePublishedSlots() throws Exception {
    int[] shared = new int[GameConstants.SHARED_ARRAY_SIZE];
    World king0 = new World(UnitType.RAT_KING, shared);
    king0.location = new MapLocation(2, 2);
    king0.round = 100;
    KingSignal.publishAtSlot(king0.rc, 0);

    World king1 = new World(UnitType.RAT_KING, shared);
    king1.location = new MapLocation(20, 20);
    king1.round = 100;
    int claimed = KingSignal.claimSecondarySlot(king1.rc);
    assertEquals(1, claimed);
    KingSignal.publishAtSlot(king1.rc, claimed);

    // Worker at (18, 19) is closer to king1 (20, 20) than king0 (2, 2); add king1 to robots
    // because (20, 20) lies inside the worker's EAST vision cone (local validation checks it).
    World nearKing1 = new World(UnitType.BABY_RAT, shared);
    nearKing1.location = new MapLocation(18, 19);
    nearKing1.round = 101;
    nearKing1.robots.add(robot(Team.A, UnitType.RAT_KING, king1.location));
    assertEquals(king1.location, KingSignal.read(nearKing1.rc));

    // Worker at (3, 4) is closer to king0 (2, 2).
    World nearKing0 = new World(UnitType.BABY_RAT, shared);
    nearKing0.location = new MapLocation(3, 4);
    nearKing0.round = 101;
    assertEquals(king0.location, KingSignal.read(nearKing0.rc));

    // otherKingNear excludes own slot and detects the other king within radiusSquared.
    assertTrue(KingSignal.otherKingNear(king1.rc, new MapLocation(4, 4), 1, 36));
    assertFalse(KingSignal.otherKingNear(king1.rc, new MapLocation(20, 20), 1, 36));
    assertEquals(king0.location, KingSignal.nearestOtherKing(king1.rc, 1));

    // higherPriorityKingNear breaks ties asymmetrically by slot index (0 < 1 < 2).
    World king2 = new World(UnitType.RAT_KING, shared);
    king2.location = new MapLocation(21, 20);
    king2.round = 100;
    KingSignal.publishAtSlot(king2.rc, 2);
    MapLocation sharedMine = new MapLocation(20, 21);
    assertFalse("Slot 0 never yields to higher slots",
        KingSignal.higherPriorityKingNear(king0.rc, sharedMine, 0, 24));
    assertFalse("Slot 1 does not yield to slot 2",
        KingSignal.higherPriorityKingNear(king1.rc, sharedMine, 1, 24));
    assertTrue("Slot 2 yields to slot 1 near the same mine",
        KingSignal.higherPriorityKingNear(king2.rc, sharedMine, 2, 24));
    assertTrue("Unassigned turn-1 king (-1) yields to established kings",
        KingSignal.higherPriorityKingNear(king2.rc, sharedMine, -1, 24));
    KingSignal.clearSlot(king2.rc, 2);

    // Clearing slot 1 causes readers to fall back to king0 immediately.
    KingSignal.clearSlot(king1.rc, 1);
    assertEquals(king0.location, KingSignal.read(nearKing1.rc));
  }

  @Test
  public void secondarySlotsRejectFullInvalidDeadAndTornRallySnapshots() throws Exception {
    int[] shared = new int[GameConstants.SHARED_ARRAY_SIZE];
    World king = new World(UnitType.RAT_KING, shared);
    king.round = 100;
    king.location = new MapLocation(4, 4);
    KingSignal.publishAtSlot(king.rc, 0);
    for (int slot = 1; slot < KingSignal.MAX_KING_SLOTS; slot++) {
      assertEquals(slot, KingSignal.claimSecondarySlot(king.rc));
      king.location = new MapLocation(4 + slot * 3, 4);
      KingSignal.publishAtSlot(king.rc, slot);
    }
    assertEquals("All 4 secondary slots fresh returns -1", -1,
        KingSignal.claimSecondarySlot(king.rc));

    // Invalid slot bounds throw IllegalArgumentException.
    try {
      KingSignal.publishAtSlot(king.rc, -1);
      fail("Expected IllegalArgumentException for slot -1");
    } catch (IllegalArgumentException expected) {
      // expected
    }
    try {
      KingSignal.clearSlot(king.rc, KingSignal.MAX_KING_SLOTS);
      fail("Expected IllegalArgumentException for slot MAX_KING_SLOTS");
    } catch (IllegalArgumentException expected) {
      // expected
    }

    // Dead secondary king in vision is rejected and reader falls back to king 0.
    int[] shared2 = new int[GameConstants.SHARED_ARRAY_SIZE];
    World k0 = new World(UnitType.RAT_KING, shared2);
    k0.location = new MapLocation(2, 2);
    k0.round = 100;
    KingSignal.publishAtSlot(k0.rc, 0);
    World k1 = new World(UnitType.RAT_KING, shared2);
    k1.location = new MapLocation(12, 10);
    k1.round = 100;
    KingSignal.publishAtSlot(k1.rc, 1);
    World worker = new World(UnitType.BABY_RAT, shared2);
    worker.location = new MapLocation(10, 10); // (12, 10) is in EAST vision cone, with no king robot
    worker.round = 100;
    assertEquals("Visible empty secondary slot falls back to king 0",
        k0.location, KingSignal.read(worker.rc));

    // Tear-safe publishRally and readRally: pause during read returns null, out-of-bounds null.
    KingSignal.publishRally(k0.rc, new MapLocation(5, 6));
    assertEquals(new MapLocation(5, 6), KingSignal.readRally(worker.rc));
    World paused = new World(UnitType.BABY_RAT, shared2);
    paused.pauseAfterReads = 1;
    assertNull("Paused rally read rejects cross-round snapshot", KingSignal.readRally(paused.rc));
    shared2[5] = 25; // x = 24 >= mapWidth 24
    assertNull("Out-of-bounds rally returns null", KingSignal.readRally(worker.rc));

    // clearSecondKing immediately clears SECOND_KING_SLOT.
    KingSignal.publishSecondKing(k1.rc);
    assertTrue(KingSignal.secondKingAlive(worker.rc));
    KingSignal.clearSecondKing(k0.rc);
    assertFalse(KingSignal.secondKingAlive(worker.rc));
  }

  @Test
  public void earlyPromotionCounterPreservesKingCoordinatesAndRevokesOldRally() throws Exception {
    int[] shared = new int[GameConstants.SHARED_ARRAY_SIZE];
    World king = new World(UnitType.RAT_KING, shared);
    for (int slot = 1; slot < KingSignal.MAX_KING_SLOTS; slot++) {
      KingSignal.publishAtSlot(king.rc, slot);
    }
    int[] before = shared.clone();
    for (int promotion = 1; promotion <= 2; promotion++) {
      KingSignal.publishPromotionFunding(king.rc, true);
      KingSignal.publishRally(king.rc, new MapLocation(5, 5));
      assertTrue(KingSignal.earlyPromotionAvailable(king.rc));
      KingSignal.recordPromotion(king.rc);
      assertEquals(promotion, shared[20]);
      assertFalse(KingSignal.promotionFunded(king.rc));
      assertNull(KingSignal.readRally(king.rc));
      for (int index = 8; index < 20; index++) {
        assertEquals("King coordinate slot " + index, before[index], shared[index]);
      }
    }
    assertFalse(KingSignal.earlyPromotionAvailable(king.rc));
    // A dead king or late promotion must not erase the lifetime early budget.
    KingSignal.clearSlot(king.rc, 1);
    KingSignal.recordLatePromotion(king.rc);
    assertFalse(KingSignal.earlyPromotionAvailable(king.rc));
  }

  private static int[] publishHome(MapLocation home, int round) throws Exception {
    int[] shared = new int[GameConstants.SHARED_ARRAY_SIZE];
    World king = new World(UnitType.RAT_KING, shared);
    king.location = home;
    king.round = round;

    KingSignal.publish(king.rc);

    assertEquals(4, king.writes);
    assertEquals(home.x, shared[0]);
    assertEquals(home.y, shared[1]);
    return shared;
  }

  private static RobotInfo robot(Team team, UnitType type, MapLocation center) {
    return new RobotInfo(301, team, type, type.health, center, Direction.EAST, 0, 0, null);
  }

  private static final class World implements InvocationHandler {
    final RobotController rc;
    final UnitType type;
    final int[] shared;
    final List<RobotInfo> robots = new ArrayList<>();
    MapLocation location = new MapLocation(10, 10);
    int round = 100;
    int writes;
    int failAfter = Integer.MAX_VALUE;
    int senseCalls;
    int reads;
    int pauseAfterReads = Integer.MAX_VALUE;
    boolean pauseDuringSensing;

    World(UnitType type, int[] shared) {
      this.type = type;
      this.shared = shared;
      rc = (RobotController) Proxy.newProxyInstance(
          RobotController.class.getClassLoader(), new Class<?>[] {RobotController.class}, this);
    }

    boolean visible(MapLocation target) {
      return target.x >= 0 && target.y >= 0 && target.x < 24 && target.y < 24
          && location.isWithinDistanceSquared(target, type.visionConeRadiusSquared,
              Direction.EAST, type.visionConeAngle, type.usesBottomLeftLocationForDistance());
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws GameActionException {
      switch (method.getName()) {
        case "getLocation":
          return location;
        case "getRoundNum":
          return round;
        case "getMapWidth":
        case "getMapHeight":
          return 24;
        case "getTeam":
          return Team.A;
        case "getType":
          return type;
        case "readSharedArray":
          int result = shared[(Integer) args[0]];
          if (++reads == pauseAfterReads) {
            round++;
            shared[2] = 0;
            shared[0] = 6;
            shared[1] = 11;
          }
          return result;
        case "writeSharedArray":
          if (writes == failAfter) {
            throw new GameActionException(
                GameActionExceptionType.CANT_DO_THAT, "Injected interrupted publication");
          }
          int index = (Integer) args[0];
          int value = (Integer) args[1];
          if (type != UnitType.RAT_KING || index < 0 || index >= shared.length
              || value < 0 || value > GameConstants.COMM_ARRAY_MAX_VALUE) {
            throw new GameActionException(
                GameActionExceptionType.CANT_DO_THAT, "Illegal shared-memory write");
          }
          shared[index] = value;
          writes++;
          return null;
        case "canSenseLocation":
          return visible((MapLocation) args[0]);
        case "senseRobotAtLocation":
          MapLocation target = (MapLocation) args[0];
          assertTrue("Local sensing must respect the worker's real vision", visible(target));
          senseCalls++;
          if (pauseDuringSensing) {
            round++;
          }
          for (RobotInfo robot : robots) {
            for (MapLocation part : robot.getType().getAllTypeLocations(robot.getLocation())) {
              if (part.equals(target)) {
                return robot;
              }
            }
          }
          return null;
        default:
          throw new AssertionError("Unsupported controller operation: " + method.getName());
      }
    }
  }
}
