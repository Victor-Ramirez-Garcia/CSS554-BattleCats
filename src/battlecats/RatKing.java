package battlecats;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;
import battlecode.common.Team;
import battlecode.common.UnitType;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class RatKing {

  //PRIVATE VARS
  private final FoodBudget foodBudget = new FoodBudget();
  private int spawned;
  // Policy: allow time to observe income and reserve 30 rounds to finish before the cutoff.
  private static final int EARLY_RALLY_MIN_ROUND = 120;
  private static final int EARLY_RALLY_MAX_ROUND = GameConstants.RAT_KING_CUTOFF_ROUND - 30;
  // Keep a cash buffer and at least 12 workers before absorbing seven in a formation.
  private static final int EARLY_RALLY_MIN_BANK = 1400;
  private static final int EARLY_RALLY_MIN_RAT_COST =
      GameConstants.BUILD_ROBOT_BASE_COST + 3 * GameConstants.BUILD_ROBOT_COST_INCREASE;
  private int kingSlot = -1;
  private int lastSignalStamp;
  private MapLocation lastSignalLocation;
  // Rally centre chosen by this king, reused while it stays passable.
  private MapLocation rally;

  //vars for finding new home
  private final Random random = new Random();
  private boolean hasFoundNewHome = false;
  private MapLocation newHome;
  //Let RatKing navigate
  private final Navigation navigation = new Navigation(3);

  //PUBLIC METHODS
  /** Runs the king's food accounting, combat, evasion, spawning, and signaling for one turn. */
  public void takeTurn(RobotController rc) throws GameActionException {
    foodBudget.observeStart(rc.getGlobalCheese());
    rc.setIndicatorString("KING spawned=" + spawned);

    //try to bite anyenemy rat in range
    if (!biteEnemyRat(rc)) {
      CatTactics.tryBite(rc, rc.senseNearbyRobots(-1, Team.NEUTRAL));
    }

    //avoid enemy threats
    List<RobotInfo> threats = senseThreats(rc);
    avoidEnemyThreats(rc, threats);

    //try to spawn a babyRat
    spawnRat(rc);

    // Select or reclaim the slot only when ready to publish. A king that missed turns
    // may find that another king already took its previous slot.
    boolean ownsSlot = kingSlot >= 0 && lastSignalLocation != null
        && KingSignal.ownsSlot(rc, kingSlot, lastSignalStamp, lastSignalLocation);
    //if you don't have a slot, flag that you need one
    if (!ownsSlot) {
      kingSlot = -1;
    }
    //
    if (kingSlot == 0 || !KingSignal.homeIsFresh(rc)) {
      takeOverSlotZero(rc);
      publishOwnLocation(rc);
      KingSignal.publishPromotionFunding(rc, foodBudget.canFeedAnotherKing());
      if (shouldPublishRally(rc, threats)) {
        KingSignal.publishRally(rc, chooseRally(rc));
      } else {
        KingSignal.publishRally(rc, null);
      }
    } else {
      if (kingSlot < 1) {
        kingSlot = KingSignal.claimSecondarySlot(rc);
      }
      if (kingSlot >= 1) {
        publishOwnLocation(rc);
      }
      KingSignal.publishSecondKing(rc);
    }

    //NAVIGATE TOWARDS A NEW HOME
    //if you're not the 0 slot king, navigate
    if(kingSlot != 0){
      //if you were just born, find where to navigate to
      if(!hasFoundNewHome){
        newHome = findNewHome(rc);
      }
      //navigate there
      navigation.moveToward(rc, newHome);
    }

    foodBudget.finishTurn(rc.getGlobalCheese());
  }

  //PRIVATE METHODS

  //find a map quarter with no friendly kings
  private MapLocation findNewHome(RobotController rc) throws GameActionException{
    //generate quareters and flags
    MapLocation mapCenter = new MapLocation(rc.getMapWidth() / 2, rc.getMapHeight() / 2);
    boolean topLeft = false;
    boolean topRight = false;
    boolean bottomLeft = false;
    boolean bottomRight = false;
    
    int origKingX = rc.readSharedArray(0);
    int origKingY = rc.readSharedArray(1);

    //quarter flags
    boolean top = origKingY >= mapCenter.y;
    boolean left = origKingX <= mapCenter.x;

    //find open quarters
    topLeft = top && left;
    topRight = top && !left;
    bottomLeft = !top && left;
    bottomRight = !top && !left;

    String[] loc = new String[3];
    int iter = 0;
    if (!topLeft){ 
      loc[iter] = "topLeft";
      iter += 1;
    }
    if (!topRight){ 
      loc[iter] = "topRight";
      iter += 1;
    }
    if (!bottomRight){ 
      loc[iter] = "bottomRight";
      iter += 1;
    }
    if (!bottomLeft){ 
      loc[iter] = "bottomLeft";
      iter += 1;
    }

    //choose an empty quarter
    int choose = random.nextInt(3);
    String target = loc[choose];

    if (target == "topLeft"){
      int xTarg = mapCenter.x/2;
      int yTarg = mapCenter.y + mapCenter.y/2;

      return new MapLocation(xTarg, yTarg);
    }
    if (target == "topRight"){
      int xTarg = mapCenter.x/2 + mapCenter.x;
      int yTarg = mapCenter.y + mapCenter.y/2;

      return new MapLocation(xTarg, yTarg);
    }
    if (target == "bottomLeft"){
      int xTarg = mapCenter.x/2;
      int yTarg = mapCenter.y/2;

      return new MapLocation(xTarg, yTarg);
    }
    if (target == "bottomRight"){
      int xTarg = mapCenter.x + mapCenter.x/2;
      int yTarg = mapCenter.y/2;

      return new MapLocation(xTarg, yTarg);
    }

    //if no acceptable locations
    return rc.getLocation();
  }
  private void publishOwnLocation(RobotController rc) throws GameActionException {
    int round = rc.getRoundNum();
    MapLocation location = rc.getLocation();
    KingSignal.publishAtSlot(rc, kingSlot);
    if (rc.getRoundNum() == round) {
      lastSignalStamp = round / 2 + 1;
      lastSignalLocation = location;
    }
  }

  private void takeOverSlotZero(RobotController rc) throws GameActionException {
    if (kingSlot > 0) {
      KingSignal.clearSlot(rc, kingSlot);
    }
    if (kingSlot != 0 && KingSignal.nearestOtherKing(rc, 0) == null) {
      KingSignal.clearSecondKing(rc);
    }
    kingSlot = 0;
  }

  private boolean shouldPublishRally(RobotController rc, List<RobotInfo> threats)
      throws GameActionException {
    int round = rc.getRoundNum();
    if (round >= BabyRat.LATE_PROMOTION_ROUND) {
      return !KingSignal.latePromotionRecorded(rc) && !KingSignal.secondKingAlive(rc);
    }
    return round >= EARLY_RALLY_MIN_ROUND
        && round <= EARLY_RALLY_MAX_ROUND
        && threats.isEmpty()
        && KingSignal.earlyPromotionAvailable(rc)
        && foodBudget.canFeedAnotherKing()
        && rc.getGlobalCheese() >= EARLY_RALLY_MIN_BANK
        && rc.getCurrentRatCost() >= EARLY_RALLY_MIN_RAT_COST;
  }

  /**
   * After cooperation ends, bites the weakest enemy rat in reach. Engine rule: a king bites up to
   * distance squared 8 and sees all around; 3mice fights at the mines next to our king, where our
   * 600-health king can thin its workers.
   */
  private boolean biteEnemyRat(RobotController rc) throws GameActionException {
    if (rc.isCooperation() || !rc.isActionReady()) {
      return false;
    }
    RobotInfo target = null;
    for (RobotInfo robot : rc.senseNearbyRobots(
        GameConstants.RAT_KING_ATTACK_DISTANCE_SQUARED, rc.getTeam().opponent())) {
      if (robot.getType() == UnitType.BABY_RAT && rc.canAttack(robot.getLocation())
          && (target == null || robot.getHealth() < target.getHealth())) {
        target = robot;
      }
    }
    if (target == null) {
      return false;
    }
    rc.attack(target.getLocation());
    return true;
  }

  /**
   * Picks the centre of a fully passable 3x3 three tiles from this king, preferring the square
   * closest to the map center so a promoted king starts on the forward side. Keeps a valid choice
   * while it remains three tiles away and passable.
   */
  private MapLocation chooseRally(RobotController rc) throws GameActionException {
    MapLocation here = rc.getLocation();
    if (rally != null
        && Math.max(Math.abs(here.x - rally.x), Math.abs(here.y - rally.y)) == 3
        && rallySquareAvailable(rc, rally)) {
      return rally;
    }
    MapLocation mapCenter = new MapLocation(rc.getMapWidth() / 2, rc.getMapHeight() / 2);
    rally = null;
    int bestDist = Integer.MAX_VALUE;
    for (Direction direction : Direction.allDirections()) {
      if (direction == Direction.CENTER) {
        continue;
      }
      MapLocation centre = here.translate(3 * direction.dx, 3 * direction.dy);
      if (rallySquareAvailable(rc, centre)) {
        int dist = centre.distanceSquaredTo(mapCenter);
        if (dist < bestDist) {
          bestDist = dist;
          rally = centre;
        }
      }
    }
    return rally;
  }

  private static boolean rallySquareAvailable(RobotController rc, MapLocation centre)
      throws GameActionException {
    // Two 3x3 footprints overlap when their centers differ by at most two in both axes.
    // Radius squared 8 covers every such offset. Fresh broadcasts avoid an occupied rally.
    return !KingSignal.otherKingNear(rc, centre, 0, 8) && passableSquare(rc, centre);
  }

  private static boolean passableSquare(RobotController rc, MapLocation centre)
      throws GameActionException {
    for (int dx = -1; dx <= 1; dx++) {
      for (int dy = -1; dy <= 1; dy++) {
        MapLocation tile = centre.translate(dx, dy);
        if (!rc.onTheMap(tile) || !rc.canSenseLocation(tile)
            || !rc.senseMapInfo(tile).isPassable()) {
          return false;
        }
      }
    }
    return true;
  }

  /** Spawns at most one Baby Rat when the food budget permits an adjacent empty location. */
  private void spawnRat(RobotController rc) throws GameActionException {
    int globalCheese = rc.getGlobalCheese();
    int ratCost = rc.getCurrentRatCost();
    boolean canSpawn = foodBudget.canSpawn(globalCheese, ratCost);
    if (!canSpawn) return;
    MapLocation[] locations = rc.getAllLocationsWithinRadiusSquared(rc.getLocation(), 8);
    for (MapLocation location : locations) {
        if (rc.canBuildRat(location)) {
            rc.buildRat(location);
            foodBudget.recordBirth(ratCost);
            spawned++;
            break;
        }
    }
  }

  /** Moves to the safest legal adjacent location while preserving delivery range to allies. */
  private void avoidEnemyThreats(RobotController rc, List<RobotInfo> threats)
      throws GameActionException {
    if (threats.isEmpty()) return;

    List<RobotInfo> allies = senseTeamAllies(rc);
    MapLocation safestLocation = null;
    long safestLocationScore = Long.MIN_VALUE;
    MapLocation here = rc.getLocation();

    MapLocation[] movableLocations = rc.getAllLocationsWithinRadiusSquared(here, 2);
    for (MapLocation location : movableLocations) {
        Direction direction = here.directionTo(location);
        if (direction == Direction.CENTER || !rc.canMove(direction)) continue;
        if (!allies.isEmpty() && !teamAlliesWithinDeliveryRange(location, allies)) continue;
        long locationCandidateScore = scoreLocationCandidateBySafety(location, threats);
        if (locationCandidateScore > safestLocationScore) {
            safestLocationScore = locationCandidateScore;
            safestLocation = location;
        }
    }
    if (safestLocation != null) {
        rc.move(here.directionTo(safestLocation));
    }
  }

  /** Returns nearby cats and enemy Baby Rats that the king should treat as threats. */
  private List<RobotInfo> senseThreats(RobotController rc) throws GameActionException {
    Team enemy = rc.getTeam() == Team.A ? Team.B : Team.A;
    RobotInfo[] sensed = rc.senseNearbyRobots();
    List<RobotInfo> threats = new ArrayList<>();
    for (RobotInfo robot : sensed) {
      if (robot.getType() == UnitType.CAT
              || (robot.getTeam() == enemy && robot.getType() == UnitType.BABY_RAT)) {
        threats.add(robot);
      }
    }
    return threats;
  }

  /** Returns nearby allied Baby Rats that may need to receive delivered cheese. */
  private List<RobotInfo> senseTeamAllies(RobotController rc) throws GameActionException {
    List<RobotInfo> allies = new ArrayList<>();
    for (RobotInfo robot : rc.senseNearbyRobots(-1, rc.getTeam())) {
        if (robot.getType() == UnitType.BABY_RAT) allies.add(robot);
    }
    return allies;
  }

  /** Checks whether a candidate location remains within cheese-delivery range of an ally. */
  private boolean teamAlliesWithinDeliveryRange(MapLocation location, List<RobotInfo> allies) {
      for (RobotInfo ally : allies) {
          if (location.distanceSquaredTo(ally.getLocation())
                  <= GameConstants.CHEESE_TRANSFER_RADIUS_SQUARED) return true;
      }
      return false;
  }

  /** Scores a candidate by rewarding distance from threats and penalizing threat vision. */
  private long scoreLocationCandidateBySafety(MapLocation location, List<RobotInfo> threats) {
    long locationScore = 0;
    for (RobotInfo threat : threats) {
      boolean cat = threat.getType() == UnitType.CAT;
      long priority = cat ? 1_000_000L : 1L;
      if (locationCandidateIsInThreatVision(location, threat)) {
        locationScore -= cat ? 1_000_000_000L : 1_000L;
      }
      locationScore += priority * location.distanceSquaredTo(threat.getLocation());
    }
    return locationScore;
  }

  /** Checks whether a candidate location is within a threat's current vision cone. */
  private boolean locationCandidateIsInThreatVision(MapLocation location, RobotInfo threat) {
    UnitType type = threat.getType();
    MapLocation threatLocation = threat.getLocation();
    Direction threatFacing = threat.getDirection();
    return threatLocation.isWithinDistanceSquared(
        location, type.visionConeRadiusSquared, threatFacing, type.visionConeAngle, false);
  }
}
