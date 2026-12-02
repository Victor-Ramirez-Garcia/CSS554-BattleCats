package battlecats;

import battlecode.common.Direction;
import battlecode.common.GameConstants;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;
import battlecode.common.Team;
import battlecode.common.TrapType;
import battlecode.common.UnitType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Minimal acceptance coverage for the rat king's evasion helpers. */
public class RatKingTest {
    private static final MapLocation KING = new MapLocation(10, 10);
    private static final MapLocation CAT_WEST = new MapLocation(7, 10);
    private static final MapLocation ALLY_NEAR = new MapLocation(10, 11);
    private static final MapLocation ALLY_FAR = new MapLocation(15, 15);

    /* SPEC: With eight or more babies, spawning preserves the food reserve.
       VALUE: No rat is spawned when the purchase would breach the reserve.
       SCENARIO: The bank contains exactly the reserve plus less than the rat cost; the 30-cheese
       price means eight to eleven babies are alive, above the rebuild band.
       PREVENTS: Spending food needed for king survival. */
    @Test public void spawnRatRejectsPurchaseBelowFoodReserve() throws Exception {
        World world = world();
        world.bank = 329;
        world.ratCost = 30;

        new RatKing().takeTurn(world.rc);

        assertEquals(0, world.births);
        assertEquals(329, world.bank);
    }

    /* SPEC: With fewer than eight babies, the king may spend down to a 100-food floor.
       VALUE: One rat is bought from a mid-reserve bank; a bank below the floor buys none.
       SCENARIO: The lowest rat prices signal that few workers remain.
       PREVENTS: A king starving on its reserve with no workers to bring food. */
    @Test public void spawnRatRebuildsBelowReserveWhenAlmostNoWorkersRemain() throws Exception {
        int[][] cases = {{265, 1, 255}, {110, 1, 100}, {109, 0, 109}};
        for (int[] c : cases) {
            World world = world();
            world.bank = c[0];
            world.ratCost = 10;

            new RatKing().takeTurn(world.rc);

            assertEquals("births at bank " + c[0], c[1], world.births);
            assertEquals("bank after " + c[0], c[2], world.bank);
        }
    }

    /* SPEC: An eligible king spawns at most one rat per turn.
       VALUE: One build occurs and its cost is deducted.
       SCENARIO: The bank covers the rat cost while preserving the reserve and a tile is available.
       PREVENTS: Missing a valid birth or overspending in one turn. */
    @Test public void spawnRatBuildsOneRatWhenAffordable() throws Exception {
        World world = world();
        world.bank = 310;
        world.ratCost = 10;

        new RatKing().takeTurn(world.rc);

        assertEquals(1, world.births);
        assertEquals(300, world.bank);
    }

    /* SPEC: Spawning requires a legal adjacent location.
       VALUE: No rat is spawned when every candidate tile is unavailable.
       SCENARIO: The bank is sufficient but the only candidate cannot be built on.
       PREVENTS: Attempting an illegal build. */
    @Test public void spawnRatDoesNothingWithoutBuildableLocation() throws Exception {
        World world = world();
        world.bank = 310;
        world.ratCost = 10;
        world.buildable = false;

        new RatKing().takeTurn(world.rc);

        assertEquals(0, world.births);
        assertEquals(310, world.bank);
    }

    @Test
    public void spawnRatDigsDirtInSpawnRingWhenAllSpawnTilesBlocked() throws Exception {
      World world = world();
      world.bank = 400;
      world.ratCost = 10;
      world.buildable = false;
      MapLocation blockedTile = KING.translate(2, 0);
      world.spawnCandidates = new MapLocation[] {blockedTile};
      world.dirt.add(blockedTile);

      new RatKing().takeTurn(world.rc);

      assertEquals(0, world.births);
      assertEquals("King clears spawn-ring dirt when no legal spawn tile exists",
          List.of(blockedTile), world.dug);
      assertEquals("Digging costs DIG_DIRT_CHEESE_COST", 395, world.bank);
    }

    @Test
    public void spawnRatPrefersLegalSpawnTileAndRespectsReserveBeforeDigging() throws Exception {
      World withOpen = world();
      withOpen.bank = 400;
      withOpen.ratCost = 10;
      MapLocation dirtTile = KING.translate(2, 2);
      MapLocation openTile = KING.translate(-2, -2);
      withOpen.spawnCandidates = new MapLocation[] {dirtTile, openTile};
      withOpen.dirt.add(dirtTile);

      new RatKing().takeTurn(withOpen.rc);

      assertEquals(1, withOpen.births);
      assertEquals(openTile, withOpen.lastBirth);
      assertTrue("Must not dig when a legal spawn tile exists", withOpen.dug.isEmpty());

      World lowBank = world();
      lowBank.bank = 200;
      lowBank.ratCost = 10;
      lowBank.buildable = false;
      MapLocation blocked = KING.translate(2, 0);
      lowBank.spawnCandidates = new MapLocation[] {blocked};
      lowBank.dirt.add(blocked);

      new RatKing().takeTurn(lowBank.rc);

      assertEquals(0, lowBank.births);
      assertTrue("Spending reserve blocks spawn-ring dig below 305", lowBank.dug.isEmpty());
    }

    @Test
    public void kingPicksUpAdjacentCheeseAndRelocatesTowardVisibleMineWhenSafe() throws Exception {
      World world = world();
      MapLocation mine = new MapLocation(14, 10);
      MapLocation onKing = KING;
      MapLocation westPile = new MapLocation(9, 10);
      MapLocation postMovePile = new MapLocation(12, 10);
      world.mines.add(mine);
      world.cheese.put(onKing, 10);
      world.cheese.put(westPile, 15);
      world.cheese.put(postMovePile, 20);

      new RatKing().takeTurn(world.rc);

      assertEquals("King moves east toward mine instead of stalling on already-collected tiles",
          new MapLocation(11, 10), world.location);
      assertTrue(world.pickups.contains(onKing));
      assertTrue(world.pickups.contains(westPile));
      assertTrue("Post-move sweep collects pile brought into pickup range",
          world.pickups.contains(postMovePile));
      assertEquals(45, world.bank);
    }

    @Test
    public void kingRespectsMineCampAndHarvestChebyshevBoundaries() throws Exception {
      World stay = world();
      stay.mines.add(new MapLocation(11, 10));
      stay.cheese.put(new MapLocation(15, 10), 20);
      new RatKing().takeTurn(stay.rc);
      assertEquals("Ignore edge pile at Chebyshev 4 when already camped at Chebyshev 1",
          KING, stay.location);

      World chase = world();
      chase.mines.add(new MapLocation(11, 10));
      chase.cheese.put(new MapLocation(14, 10), 20);
      new RatKing().takeTurn(chase.rc);
      assertEquals("Step toward uncollected pile within Chebyshev 3 of mine",
          new MapLocation(11, 10), chase.location);
    }

    @Test
    public void kingDigsDirtOnlyWhenDestinationThreeByThreeHasNoWall() throws Exception {
      // Destination center (11, 10) leading edge is x=12, y=9..11; blocking all 3 east-ish
      // moves with dirt at (12, 10) lets digging clear the path and step east in the same turn.
      World dirtOnly = world();
      dirtOnly.bank = 400;
      dirtOnly.mines.add(new MapLocation(14, 10));
      dirtOnly.dirt.add(new MapLocation(12, 10));
      dirtOnly.dirt.add(new MapLocation(12, 12));
      dirtOnly.dirt.add(new MapLocation(12, 8));
      new RatKing().takeTurn(dirtOnly.rc);
      assertEquals("Digs leading-edge dirt when no wall blocks destination 3x3",
          List.of(new MapLocation(12, 10)), dirtOnly.dug);
      assertEquals("Steps into the newly cleared tile in the same turn",
          new MapLocation(11, 10), dirtOnly.location);
      assertEquals("Action cooldown from digging prevents also spawning on the same turn",
          0, dirtOnly.births);

      World withWall = world();
      withWall.bank = 400;
      withWall.mines.add(new MapLocation(14, 10));
      withWall.dirt.add(new MapLocation(12, 10));
      withWall.dirt.add(new MapLocation(12, 12));
      withWall.dirt.add(new MapLocation(12, 8));
      withWall.walls.add(new MapLocation(12, 11));
      new RatKing().takeTurn(withWall.rc);
      assertTrue("Must not waste cheese/cooldown digging dirt when a wall also blocks the 3x3",
          withWall.dug.isEmpty());
    }

    @Test
    public void kingSpawnsEmergencyDefenderFacingAttackerOnlyAfterBetrayal() throws Exception {
      // Pin the king in place (walls on east side) so spawn candidates stay at real distSq <= 8.
      World attack = world(enemy(UnitType.BABY_RAT, new MapLocation(7, 10)));
      attack.cooperation = false;
      attack.bank = 200;
      attack.ratCost = 40;
      attack.facing = Direction.EAST;
      attack.blockedMoves = true;
      attack.spawnCandidates = new MapLocation[] {
          KING.translate(2, 0), KING.translate(-2, 0)
      };
      new RatKing().takeTurn(attack.rc);
      assertEquals(1, attack.births);
      assertEquals("Spawn closest to attacker on the west",
          KING.translate(-2, 0), attack.lastBirth);
      assertEquals("King turns toward attacker before buildRat so defender inherits facing",
          Direction.WEST, attack.facing);

      World coop = world(enemy(UnitType.BABY_RAT, new MapLocation(8, 10)));
      coop.cooperation = true;
      coop.bank = 200;
      coop.ratCost = 40;
      new RatKing().takeTurn(coop.rc);
      assertEquals("Cooperation must not trigger emergency defense spawning", 0, coop.births);

      World catOnly = world(robot(UnitType.CAT, CAT_WEST, Team.NEUTRAL));
      catOnly.cooperation = false;
      catOnly.bank = 200;
      catOnly.ratCost = 40;
      new RatKing().takeTurn(catOnly.rc);
      assertEquals("Neutral cat alone must not trigger emergency rat-defense spawning",
          0, catOnly.births);
    }

    @Test
    public void kingStillEvadesCatWhenNoEscapePreservesAllyDeliveryRange() throws Exception {
      World world = world(
          robot(UnitType.CAT, CAT_WEST, Team.NEUTRAL),
          friend(UnitType.BABY_RAT, new MapLocation(10, 14)));
      new RatKing().takeTurn(world.rc);

      assertEquals("King must not freeze and die to preserve ally delivery range", 1, world.moves);
      assertTrue(world.location.distanceSquaredTo(CAT_WEST) > KING.distanceSquaredTo(CAT_WEST));
    }

    @Test
    public void secondaryKingPublishesCoordinatesAvoidsOtherKingsMineAndSpreads() throws Exception {
      World second = world();
      second.round = 200;
      second.bank = 2000;
      second.shared[0] = 8;
      second.shared[1] = 10;
      second.shared[2] = 200 / 2 + 1;
      second.mines.add(new MapLocation(11, 10));

      new RatKing().takeTurn(second.rc);

      assertEquals(second.location.x, second.shared[8]);
      assertEquals(second.location.y, second.shared[9]);
      assertEquals(200 / 2 + 1, second.shared[10]);
      assertEquals(200 / 2 + 1, second.shared[7]);
      assertTrue("Secondary king spreads toward map center instead of camping King 0's mine",
          second.location.distanceSquaredTo(new MapLocation(15, 15))
              < KING.distanceSquaredTo(new MapLocation(15, 15)));
    }

    @Test
    public void secondaryKingsBreakMineTiesAsymmetricallyWithoutMutualAbandonment()
        throws Exception {
      // King 0 is far away at (2, 2); King 1 (slot 1) at (10, 10) and King 2 (slot 2) at (10, 14)
      // both see mine at (12, 12) within r^2 <= 24. King 1 keeps the mine; King 2 yields & spreads.
      World king1World = world();
      king1World.round = 200;
      king1World.bank = 0;
      king1World.shared[0] = 2;
      king1World.shared[1] = 2;
      king1World.shared[2] = 200 / 2 + 1;
      king1World.mines.add(new MapLocation(12, 12));
      RatKing king1 = new RatKing();
      king1.takeTurn(king1World.rc); // claims slot 1 at (11, 11)

      // Publish King 2 in slot 2 right next to the mine; King 1 must NOT abandon it on next turn.
      king1World.round = 201;
      king1World.shared[2] = 201 / 2 + 1;
      king1World.shared[11] = 10;
      king1World.shared[12] = 14;
      king1World.shared[13] = 201 / 2 + 1;
      king1World.actionUsedRound = -1;
      MapLocation before = king1World.location;
      king1.takeTurn(king1World.rc);
      assertEquals("Slot 1 stays camped at Chebyshev 1 of its mine despite slot 2 nearby",
          before, king1World.location);
    }
    @Test
    public void publishesItsFinalLocationAfterEvadingACat() throws Exception {
    World world = world(robot(UnitType.CAT, CAT_WEST, Team.NEUTRAL));

    new RatKing().takeTurn(world.rc);

    assertEquals(1, world.moves);
    assertEquals(world.location.x, world.shared[0]);
    assertEquals(world.location.y, world.shared[1]);
    assertEquals("Round 100 is published in two-round bucket 51", 51, world.shared[2]);
  }

    @Test
    public void onlyOneKingPublishesTheHomeUntilItsSignalLapses() throws Exception {
    // SPEC: With a promoted second king, rats must all be told the same home.
    // SCENARIO: Another king published at (3, 4) on round 100; this king then takes turns.
    // PREVENTS: Two kings overwriting the home each round, so rats split by turn order.
    World world = world();
    world.shared[0] = 3;
    world.shared[1] = 4;
    world.shared[2] = 51;
    RatKing king = new RatKing();

    king.takeTurn(world.rc);
    assertEquals("A fresh signal belongs to the other king", 3, world.shared[0]);

    world.round = 104; // Stamp 51 is four rounds old: the owner stopped publishing.
    king.takeTurn(world.rc);
    assertEquals(world.location.x, world.shared[0]);
    assertEquals(53, world.shared[2]);

    world.round = 106;
    king.takeTurn(world.rc);
    assertEquals("The new owner keeps publishing", world.location.x, world.shared[0]);
    assertEquals(54, world.shared[2]);
  }

    @Test
    public void publishesAPassableRallySquareThreeTilesAwayInTheLateGame() throws Exception {
    // SPEC: From round 1850 the king publishes where workers gather to form a second king.
    // VALUE: The centre is three tiles from the king, so its 3x3 never overlaps the king's, and
    // every tile in that 3x3 is passable. Before the window nothing is published.
    World early = world();
    early.round = 1849;
    new RatKing().takeTurn(early.rc);
    assertEquals(0, early.shared[5]);
    assertEquals(0, early.shared[6]);

    World late = world();
    late.round = 1900;
    MapLocation north = KING.translate(0, 3);
    late.walls.add(north.translate(1, 1)); // spoils the first candidate square
    new RatKing().takeTurn(late.rc);
    MapLocation rally = new MapLocation(late.shared[5] - 1, late.shared[6] - 1);
    MapLocation king = late.location;
    assertEquals(3, Math.max(Math.abs(rally.x - king.x), Math.abs(rally.y - king.y)));
    for (int dx = -1; dx <= 1; dx++) {
      for (int dy = -1; dy <= 1; dy++) {
        assertFalse(late.walls.contains(rally.translate(dx, dy)));
      }
    }
  }

    @Test
    public void aKingThatDoesNotOwnTheSignalAnnouncesItselfAsTheSecondKing() throws Exception {
    // SPEC: Workers stop rallying for a late king while a second king is alive.
    // VALUE: A king that sees another king's fresh home signal stamps slot 7 and leaves the home
    // and rally slots alone; the owner does not stamp it.
    World second = world();
    second.round = 1900;
    second.shared[0] = 3;
    second.shared[1] = 4;
    second.shared[2] = 1900 / 2 + 1;
    new RatKing().takeTurn(second.rc);
    assertEquals(1900 / 2 + 1, second.shared[7]);
    assertEquals(3, second.shared[0]);
    assertEquals(0, second.shared[5]);

    World owner = world();
    owner.round = 1900;
    new RatKing().takeTurn(owner.rc);
    assertEquals(0, owner.shared[7]);
  }

    @Test
    public void biteTheWeakestEnemyRatInReachOnlyAfterCooperation() throws Exception {
    // SPEC: After a betrayal the king bites enemy Baby Rats within distance squared 8.
    // VALUE: It picks the weakest one in reach, ignores rats out of reach, and bites nobody
    // during cooperation (that would be our backstab).
    MapLocation near = KING.translate(2, 0);
    MapLocation weakNear = KING.translate(0, 2);
    MapLocation far = KING.translate(4, 0);
    Object[][] cases = {
      {"after betrayal", false, List.of(weakNear)},
      {"cooperation", true, List.of()},
    };
    for (Object[] c : cases) {
      RobotInfo strong = new RobotInfo(201, Team.B, UnitType.BABY_RAT, 100, near,
          Direction.NORTH, 0, 0, null);
      RobotInfo weak = new RobotInfo(202, Team.B, UnitType.BABY_RAT, 40, weakNear,
          Direction.NORTH, 0, 0, null);
      RobotInfo weakest = new RobotInfo(203, Team.B, UnitType.BABY_RAT, 10, far,
          Direction.NORTH, 0, 0, null);
      World world = world(strong, weak, weakest);
      world.cooperation = (boolean) c[1];

      new RatKing().takeTurn(world.rc);

      assertEquals((String) c[0], c[2], world.bites);
    }
  }

    @Test
    public void neutralCatTriggersTheExistingEvasionPolicy() throws Exception {
    World world = world(robot(UnitType.CAT, CAT_WEST, Team.NEUTRAL));

    new RatKing().takeTurn(world.rc);

    assertEquals("The visible neutral cat must trigger an escape move", 1, world.moves);
    assertTrue(world.location.distanceSquaredTo(CAT_WEST) > KING.distanceSquaredTo(CAT_WEST));
  }

    /* SPEC: Enemy threats trigger evasion.
       VALUE: The king moves farther from a sensed cat.
       SCENARIO: An enemy cat is west of the king.
       PREVENTS: Remaining exposed to an enemy attack. */
    @Test public void avoidEnemyThreatsMovesFromEnemyCat() throws Exception {
        World world = world(enemy(UnitType.CAT, CAT_WEST));
        new RatKing().takeTurn(world.rc);
        assertTrue(world.location.distanceSquaredTo(CAT_WEST) > 9);
    }

    /* SPEC: Threat avoidance is inactive without enemy threats.
       VALUE: The king remains stationary.
       SCENARIO: Only a friendly unit is sensed.
       PREVENTS: Unnecessary movement. */
    @Test public void avoidEnemyThreatsDoesNotMoveWithoutEnemyThreats() throws Exception {
        World world = world(friend(UnitType.BABY_RAT, ALLY_NEAR));
        new RatKing().takeTurn(world.rc);
        assertEquals(KING, world.location);
        assertEquals(0, world.moves);
    }

    /* SPEC: Enemy cats and Baby Rats are threats.
       VALUE: Both enemy threat types are returned while friendly units are ignored.
       SCENARIO: The king senses one enemy cat, one enemy Baby Rat, and one friendly Baby Rat.
       PREVENTS: Failing to evade an enemy or evading an ally. */
    @Test public void senseThreatsFiltersByEnemyThreatTypes() throws Exception {
        World world = world(enemy(UnitType.CAT, CAT_WEST),
                enemy(UnitType.BABY_RAT, new MapLocation(8, 10)),
                friend(UnitType.BABY_RAT, ALLY_NEAR));

        List<RobotInfo> threats = senseThreats(world);

        assertEquals(2, threats.size());
        assertTrue(threats.stream().allMatch(robot -> robot.getTeam() == Team.B));
    }

    /* SPEC: Friendly baby-rat allies are discovered.
       VALUE: A nearby friendly baby rat is returned.
       SCENARIO: A friendly baby rat is sensed.
       PREVENTS: Losing valid cheese-delivery allies. */
    @Test public void senseTeamAlliesReturnsFriendlyBabyRats() throws Exception {
        World world = world(friend(UnitType.BABY_RAT, ALLY_NEAR));
        assertEquals(1, findAllies(world).size());
    }

    /* SPEC: Invalid units are excluded from the ally list.
       VALUE: Enemy baby rats and non-baby units are rejected.
       SCENARIO: An enemy baby rat and enemy cat are sensed.
       PREVENTS: Maintaining delivery range to the wrong unit. */
    @Test public void senseTeamAlliesRejectsInvalidAllies() throws Exception {
        World world = world(enemy(UnitType.BABY_RAT, ALLY_NEAR), enemy(UnitType.CAT, ALLY_FAR));
        assertTrue(findAllies(world).isEmpty());
    }

    /* SPEC: Nearby allies are within delivery range.
       VALUE: A legal transfer tile is accepted.
       SCENARIO: The candidate is adjacent to a friendly baby rat.
       PREVENTS: Rejecting valid cheese delivery. */
    @Test public void withinDeliveryRangeAcceptsNearbyAlly() throws Exception {
        World world = world();
        assertTrue(withinDeliveryRange(world, new MapLocation(11, 10),
                Collections.singletonList(friend(UnitType.BABY_RAT, ALLY_NEAR))));
    }

    /* SPEC: Distant allies are outside delivery range.
       VALUE: An invalid transfer tile is rejected.
       SCENARIO: The candidate is far from the friendly baby rat.
       PREVENTS: Claiming delivery is possible when it is not. */
    @Test public void withinDeliveryRangeRejectsDistantAlly() throws Exception {
        World world = world();
        assertFalse(withinDeliveryRange(world, KING,
                Collections.singletonList(friend(UnitType.BABY_RAT, ALLY_FAR))));
    }

    /* SPEC: Threat vision identifies visible tiles.
       VALUE: A tile in front of an enemy cat is visible.
       SCENARIO: The candidate is east of an east-facing cat.
       PREVENTS: Failing to evade a visible threat. */
    @Test public void isInThreatVisionAcceptsVisibleTile() throws Exception {
        assertTrue(isInThreatVision(new MapLocation(10, 10), enemy(UnitType.CAT, CAT_WEST)));
    }

    /* SPEC: Threat vision rejects distant tiles.
       VALUE: A tile outside the cone is not visible.
       SCENARIO: The candidate is far from the enemy cat.
       PREVENTS: Evasion from non-threatening locations. */
    @Test public void isInThreatVisionRejectsDistantTile() throws Exception {
        assertFalse(isInThreatVision(new MapLocation(0, 0), enemy(UnitType.CAT, CAT_WEST)));
    }

    /* SPEC: Safety scoring rewards distance from threats.
       VALUE: A farther candidate receives a higher score for the same threat.
       SCENARIO: Two candidates are evaluated against one enemy Baby Rat.
       PREVENTS: Selecting a closer location when no stronger safety constraint applies. */
    @Test public void scoreLocationCandidateBySafetyPrefersFartherCandidate() throws Exception {
        RobotInfo threat = enemy(UnitType.BABY_RAT, new MapLocation(8, 10));

        assertTrue(scoreLocationCandidateBySafety(new MapLocation(12, 10),
                Collections.singletonList(threat))
                > scoreLocationCandidateBySafety(new MapLocation(10, 10),
                Collections.singletonList(threat)));
    }

    /** Invokes the private ally-sensing method through the test controller. */
    @SuppressWarnings("unchecked")
    private static List<RobotInfo> findAllies(World world) throws Exception {
        Method method = RatKing.class.getDeclaredMethod("senseTeamAllies", RobotController.class);
        method.setAccessible(true);
        return (List<RobotInfo>) method.invoke(new RatKing(), world.rc);
    }
    /** Invokes the private threat-sensing method through the test controller. */
    @SuppressWarnings("unchecked")
    private static List<RobotInfo> senseThreats(World world) throws Exception {
        Method method = RatKing.class.getDeclaredMethod("senseThreats", RobotController.class);
        method.setAccessible(true);
        return (List<RobotInfo>) method.invoke(new RatKing(), world.rc);
    }
    /** Invokes the private delivery-range predicate. */
    private static boolean withinDeliveryRange(
            World world, MapLocation location, List<RobotInfo> allies) throws Exception {
        Method method = RatKing.class.getDeclaredMethod(
                "teamAlliesWithinDeliveryRange", MapLocation.class, List.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(new RatKing(), location, allies);
    }
    /** Invokes the private threat-vision predicate. */
    private static boolean isInThreatVision(MapLocation location, RobotInfo threat)
            throws Exception {
        Method method = RatKing.class.getDeclaredMethod(
                "locationCandidateIsInThreatVision", MapLocation.class, RobotInfo.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(new RatKing(), location, threat);
    }
    private static long scoreLocationCandidateBySafety(MapLocation location, List<RobotInfo> threats)
            throws Exception {
        Method method = RatKing.class.getDeclaredMethod(
                "scoreLocationCandidateBySafety", MapLocation.class, List.class);
        method.setAccessible(true);
        return (Long) method.invoke(new RatKing(), location, threats);
    }
    private static RobotInfo enemy(UnitType type, MapLocation location) {
        return robot(type, location, Team.B);
    }

    private static RobotInfo friend(UnitType type, MapLocation location) {
        return robot(type, location, Team.A);
    }

    private static RobotInfo robot(UnitType type, MapLocation location, Team team) {
        return new RobotInfo(
                location.x * 100 + location.y,
                team,
                type,
                1,
                location,
                Direction.EAST,
                0,
                0,
                null);
    }

  @Test
    public void primaryKingPublishesEarlyRallyWhenFundedRichAndSafe() throws Exception {
    World world = world();
    RatKing king = new RatKing();
    world.bank = 1399;
    world.ratCost = 40;
    world.buildable = false; // prevent births from draining bank during the 100-turn warmup
    for (int t = 1; t <= 120; t++) {
      world.round = t;
      world.bank += 5; // +5/turn -> 100-turn surplus = 500 >= 300, bank = 1999 at t=120
      king.takeTurn(world.rc);
    }
    assertTrue("Early rally published by round 120 when funded, rich, and ratCost >= 40",
        world.shared[5] > 0 && world.shared[6] > 0);
    // Forming Sprint 4's third simultaneous living king requires ratCost >= 50 and bank >= 2000.
    world.round = 121;
    world.shared[7] = 121 / 2 + 1;
    world.shared[3] = 1;
    world.shared[20] = 1;
    world.ratCost = 50;
    king.takeTurn(world.rc);
    assertEquals("Third king waits for bank >= 2000", 0, world.shared[5]);

    world.bank = 2000;
    world.ratCost = 40;
    king.takeTurn(world.rc);
    assertEquals("Third king waits for 16+ babies (ratCost >= 50)", 0, world.shared[5]);

    world.ratCost = 50;
    king.takeTurn(world.rc);
    assertTrue("Third simultaneous king rallies once bank >= 2000 and ratCost >= 50",
        world.shared[5] > 0 && world.shared[6] > 0);
    MapLocation occupied = new MapLocation(world.shared[5] - 1, world.shared[6] - 1);
    world.shared[8] = occupied.x;
    world.shared[9] = occupied.y;
    world.shared[10] = 121 / 2 + 1;
    king.takeTurn(world.rc);
    assertTrue("Publishes a replacement rally", world.shared[5] > 0 && world.shared[6] > 0);
    MapLocation replacement = new MapLocation(world.shared[5] - 1, world.shared[6] - 1);
    assertTrue("New rally cannot overlap an existing king's 3x3 footprint",
        replacement.distanceSquaredTo(occupied) > 8);

    world.round = 122;
    world.shared[20] = 2;
    king.takeTurn(world.rc);
    assertEquals(0, world.shared[5]);
    assertEquals(0, world.shared[6]);
  }

  @Test
  public void primaryKingHoldsPositionDuringActiveRally() throws Exception {
    World world = world();
    RatKing king = new RatKing();
    world.bank = 1600;
    world.ratCost = 40;
    world.buildable = false;
    for (int t = 1; t <= 119; t++) {
      world.round = t;
      world.bank += 5;
      king.takeTurn(world.rc);
    }
    assertEquals("Before round 120, early rally must not publish", 0, world.shared[5]);

    world.round = 120;
    world.mines.add(new MapLocation(13, 10));
    world.cheese.put(new MapLocation(13, 10), 20);
    MapLocation before = world.location;
    king.takeTurn(world.rc);
    assertTrue("Early rally published at round 120", world.shared[5] > 0 && world.shared[6] > 0);
    assertEquals("King 0 holds position while actively rallying", before, world.location);
  }

  @Test
  public void secondaryKingTakeoverClearsOldSlotAndSecondKingStamp() throws Exception {
    World world = world();
    RatKing king2 = new RatKing();
    world.round = 200;
    world.shared[0] = 3;
    world.shared[1] = 4;
    world.shared[2] = 200 / 2 + 1; // King 0 is fresh
    king2.takeTurn(world.rc);
    assertEquals(200 / 2 + 1, world.shared[10]); // claimed slot 1
    assertEquals(200 / 2 + 1, world.shared[7]); // stamped SECOND_KING_SLOT

    // King 0 dies; 4 rounds later slot 0 is stale -> King 2 takes over slot 0 and clears slot 1 & 7.
    world.round = 204;
    king2.takeTurn(world.rc);
    assertEquals(world.location.x, world.shared[0]);
    assertEquals(204 / 2 + 1, world.shared[2]);
    assertEquals("Old secondary slot stamp must be cleared on takeover", 0, world.shared[10]);
    assertEquals("SECOND_KING_SLOT must be cleared when no other king exists", 0, world.shared[7]);
  }

  @Test
  public void returningSecondaryDoesNotOverwriteAnotherKingsFreshSlot() throws Exception {
    World original = world();
    original.round = 200;
    original.shared[2] = 101;
    RatKing king = new RatKing();
    king.takeTurn(original.rc);
    assertEquals(101, original.shared[10]);

    original.round = 204;
    original.shared[2] = 103; // The primary still publishes separately.
    original.shared[8] = 18;
    original.shared[9] = 18;
    original.shared[10] = 103; // Another king reclaimed the stale secondary slot.
    king.takeTurn(original.rc);

    assertEquals(18, original.shared[8]);
    assertEquals(18, original.shared[9]);
    assertEquals(103, original.shared[10]);
    assertEquals(original.location.x, original.shared[11]);
    assertEquals(original.location.y, original.shared[12]);
    assertEquals(103, original.shared[13]);
  }

    private static World world(RobotInfo... robots) {
        World world = new World();
        Collections.addAll(world.robots, robots);
        return world;
    }

    /** Minimal deterministic {@link RobotController} substitute for acceptance tests. */
    private static final class World implements InvocationHandler {
        final RobotController rc;
        final List<RobotInfo> robots = new ArrayList<>();
        MapLocation location = KING;
        Direction facing = Direction.NORTH;
        int moves;
        int bank;
        int ratCost = 10;
        int births;
        MapLocation lastBirth;
        MapLocation[] spawnCandidates;
        int round = 100;
        int actionUsedRound = -1;
        boolean buildable = true;
        boolean blockedMoves;
        boolean cooperation = true;
        final List<MapLocation> bites = new ArrayList<>();
        final List<MapLocation> pickups = new ArrayList<>();
        final List<MapLocation> dug = new ArrayList<>();
        final java.util.Map<MapLocation, Integer> cheese = new java.util.HashMap<>();
        final java.util.Set<MapLocation> mines = new java.util.HashSet<>();
        final java.util.Set<MapLocation> dirt = new java.util.HashSet<>();
        final java.util.Set<MapLocation> walls = new java.util.HashSet<>();
        final int[] shared = new int[GameConstants.SHARED_ARRAY_SIZE];
        World() {
            rc = (RobotController)
                    Proxy.newProxyInstance(
                            RobotController.class.getClassLoader(),
                            new Class<?>[] {RobotController.class},
                            this);
        }

        /** Returns deterministic values for the controller methods used by {@link RatKing}. */
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "getLocation": return location;
                case "getDirection": return facing;
                case "canTurn":
                    return args == null || args.length == 0 || args[0] != Direction.CENTER;
                case "turn": facing = (Direction) args[0]; return null;
                case "getTeam": return Team.A;
                case "getType": return UnitType.RAT_KING;
                case "getRoundNum": return round;
                case "getGlobalCheese":
                case "getAllCheese":
                    return bank;
                case "getCurrentRatCost": return ratCost;
                case "getAllLocationsWithinRadiusSquared":
                    if (spawnCandidates != null && (Integer) args[1] == 8) {
                        return spawnCandidates;
                    }
                    return new MapLocation[] {location.add(Direction.EAST)};
                case "canBuildRat": {
                    MapLocation at = (MapLocation) args[0];
                    return buildable && actionUsedRound != round && births == 0 && bank >= ratCost
                        && location.distanceSquaredTo(at) <= 8
                        && !dirt.contains(at)
                        && !walls.contains(at);
                }
                case "buildRat":
                    births++;
                    actionUsedRound = round;
                    lastBirth = (MapLocation) args[0];
                    bank -= ratCost;
                    return null;
                case "senseNearbyRobots": {
                    Team requested = args != null && args.length > 1 ? (Team) args[1] : null;
                    return robots.stream()
                            .filter(r -> requested == null || r.getTeam() == requested)
                            .filter(r -> location.distanceSquaredTo(r.getLocation()) <= 100)
                            .toArray(RobotInfo[]::new);
                }
                case "senseNearbyMapInfos": {
                    int maxDistSq = args != null && args.length == 1 ? (Integer) args[0] : 25;
                    List<MapInfo> infos = new ArrayList<>();
                    for (MapLocation m : mines) {
                        if (location.distanceSquaredTo(m) <= maxDistSq) {
                            infos.add(new MapInfo(m, true, null, false, false,
                                    cheese.getOrDefault(m, 0), TrapType.NONE, true));
                        }
                    }
                    for (java.util.Map.Entry<MapLocation, Integer> e : cheese.entrySet()) {
                        if (!mines.contains(e.getKey())
                                && location.distanceSquaredTo(e.getKey()) <= maxDistSq) {
                            infos.add(new MapInfo(e.getKey(), true, null, false, false,
                                    e.getValue(), TrapType.NONE, false));
                        }
                    }
                    return infos.toArray(new MapInfo[0]);
                }
                case "canPickUpCheese": {
                    MapLocation at = (MapLocation) args[0];
                    return cheese.getOrDefault(at, 0) > 0
                            && location.distanceSquaredTo(at) <= 2;
                }
                case "pickUpCheese": {
                    MapLocation at = (MapLocation) args[0];
                    bank += cheese.remove(at);
                    pickups.add(at);
                    return null;
                }
                case "canRemoveDirt": {
                    MapLocation at = (MapLocation) args[0];
                    return actionUsedRound != round
                        && dirt.contains(at)
                        && location.distanceSquaredTo(at) <= 8
                        && bank >= GameConstants.DIG_DIRT_CHEESE_COST;
                }
                case "removeDirt": {
                    MapLocation at = (MapLocation) args[0];
                    actionUsedRound = round;
                    dirt.remove(at);
                    dug.add(at);
                    bank -= GameConstants.DIG_DIRT_CHEESE_COST;
                    return null;
                }
                case "isMovementReady": return true;
                case "canMove": {
                    if (blockedMoves) {
                        return false;
                    }
                    Direction dir = (Direction) args[0];
                    MapLocation next = location.add(dir);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = -1; dy <= 1; dy++) {
                            MapLocation tile = next.translate(dx, dy);
                            if (tile.x < 0 || tile.y < 0 || tile.x >= 30 || tile.y >= 30
                                    || walls.contains(tile) || dirt.contains(tile)) {
                                return false;
                            }
                        }
                    }
                    return true;
                }
                case "move": location = location.add((Direction) args[0]); moves++; return null;
                case "readSharedArray": return shared[(Integer) args[0]];
                case "writeSharedArray": shared[(Integer) args[0]] = (Integer) args[1]; return null;
                case "setIndicatorString": return null;
                case "isCooperation": return cooperation;
                case "isActionReady": return actionUsedRound != round;
                case "canAttack": {
                    MapLocation at = (MapLocation) args[0];
                    return actionUsedRound != round
                            && location.distanceSquaredTo(at)
                            <= GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED;
                }
                case "attack":
                    actionUsedRound = round;
                    bites.add((MapLocation) args[0]);
                    return null;
                case "getMapWidth":
                case "getMapHeight":
                    return 30;
                case "onTheMap": {
                    MapLocation at = (MapLocation) args[0];
                    return at.x >= 0 && at.y >= 0 && at.x < 30 && at.y < 30;
                }
                case "canSenseLocation": return true;
                case "senseMapInfo": {
                    MapLocation at = (MapLocation) args[0];
                    boolean wall = walls.contains(at);
                    boolean isDirt = dirt.contains(at);
                    return new MapInfo(at, !wall && !isDirt, null, wall, isDirt, 0,
                            TrapType.NONE, false);
                }
                default:
                    return method.getReturnType() == boolean.class
                            ? false
                            : method.getReturnType() == int.class ? 0 : null;
            }
        }
    }
}
