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
    world.bank = 1600;
    world.ratCost = 40;
    world.buildable = false; // prevent births from draining bank during the 100-turn warmup
    for (int t = 1; t <= 120; t++) {
      world.round = t;
      world.bank += 5; // +5/turn -> 100-turn surplus = 500 >= 300 (canFeedAnotherKing = true)
      king.takeTurn(world.rc);
    }
    assertTrue("Early rally published by round 120 when funded, rich, and ratCost >= 40",
        world.shared[5] > 0 && world.shared[6] > 0);
    // A second king does not stop gathering for Sprint 4's third living king.
    world.round = 121;
    world.shared[7] = 121 / 2 + 1;
    world.shared[3] = 1;
    world.shared[20] = 1;
    king.takeTurn(world.rc);
    assertTrue("Second early formation remains enabled", world.shared[5] > 0);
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
        int moves;
        int bank;
        int ratCost = 10;
        int births;
        int round = 100;
        boolean buildable = true;
        boolean cooperation = true;
        final List<MapLocation> bites = new ArrayList<>();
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
                case "getTeam": return Team.A;
                case "getType": return UnitType.RAT_KING;
                case "getRoundNum": return round;
                case "getGlobalCheese":
                case "getAllCheese":
                    return bank;
                case "getCurrentRatCost": return ratCost;
                case "getAllLocationsWithinRadiusSquared":
                    return new MapLocation[] {location.add(Direction.EAST)};
                case "canBuildRat":
                    return buildable && births == 0 && bank >= ratCost;
                case "buildRat":
                    births++;
                    bank -= ratCost;
                    return null;
                case "senseNearbyRobots": {
                    Team requested = args != null && args.length > 1 ? (Team) args[1] : null;
                    return robots.stream()
                            .filter(r -> requested == null || r.getTeam() == requested)
                            .filter(r -> location.distanceSquaredTo(r.getLocation()) <= 100)
                            .toArray(RobotInfo[]::new);
                }
                case "canMove": return true;
                case "move": location = location.add((Direction) args[0]); moves++; return null;
                case "readSharedArray": return shared[(Integer) args[0]];
                case "writeSharedArray": shared[(Integer) args[0]] = (Integer) args[1]; return null;
                case "setIndicatorString": return null;
                case "isCooperation": return cooperation;
                case "isActionReady": return true;
                case "canAttack": {
                    MapLocation at = (MapLocation) args[0];
                    return location.distanceSquaredTo(at)
                            <= GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED;
                }
                case "attack": bites.add((MapLocation) args[0]); return null;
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
                    boolean open = !walls.contains(at);
                    return new MapInfo(at, open, null, !open, false, 0, TrapType.NONE, false);
                }
                default:
                    return method.getReturnType() == boolean.class
                            ? false
                            : method.getReturnType() == int.class ? 0 : null;
            }
        }
    }
}
