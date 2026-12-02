package battlecats;

import battlecode.common.GameActionException;
import battlecode.common.GameConstants;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;
import battlecode.common.UnitType;

/**
 * Fresh multi-king coordinates, promotion funding, and rally square over the shared array.
 * King 0 owns slots 0..2 and publishes funding/rally; up to four additional kings (matching
 * GameConstants.MAX_NUMBER_OF_RAT_KINGS = 5) claim slots 8..19 (three slots each) and stamp
 * SECOND_KING_SLOT. Readers scan all fresh king slots and return the nearest living king.
 */
public final class KingSignal {

  //PUBLIC VARS
  // Engine rule (GameConstants.MAX_NUMBER_OF_RAT_KINGS = 5): at most five kings can exist at once.
  public static final int MAX_KING_SLOTS = GameConstants.MAX_NUMBER_OF_RAT_KINGS;


  //PRIVATE VARS
  private static final int X_SLOT = 0;
  private static final int Y_SLOT = 1;
  private static final int STAMP_SLOT = 2;    //A validation var, for if something tries to read the sharred array
                                                //after RK was cut off for using too much bytecode
  // Experimental freshness window: accept the previous king turn plus timestamp quantization.
  private static final int MAX_AGE_ROUNDS = 3;
  // Legacy promotion marker; retained for late-promotion readers and older saved signals.
  private static final int PROMOTION_SLOT = 3;
  // PROMOTION_SLOT value written by a late promotion; 1 marks an earlier, income-funded one.
  private static final int LATE_PROMOTION = 2;
  // Two-round stamp, as in STAMP_SLOT, while a king reports income that could feed another king.
  // Zero means not funded; a stale stamp means no king has confirmed it recently.
  private static final int FUNDING_SLOT = 4;
  // Rally centre for forming another king, stored as x + 1 and y + 1 so zero means none.
  private static final int RALLY_X_SLOT = 5;
  private static final int RALLY_Y_SLOT = 6;
  // Two-round stamp from any king that does not own the home signal, i.e. a second king.
  private static final int SECOND_KING_SLOT = 7;
  // Secondary king coordinates for slots 1..4: 3 ints each (x, y, stamp) in indices 8..19.
  private static final int EXTRA_KING_BASE_SLOT = 8;
  private static final int EXTRA_KING_STRIDE = 3;
  // Sprint 4 needs two new kings. Count lifetime early promotions, including kings that die.
  // Slots 8..19 belong to coordinates; slot 20 must not overlap those broadcasts.
  private static final int EARLY_PROMOTION_COUNT_SLOT = 20;
  private static final int EARLY_PROMOTION_LIMIT = 2;


  //PUBLIC METHODS
  /**
   * Returns whether some king published the primary home within the freshness window. A king that
   * does not own slot 0 takes it over only when this is false, for example after the owner died.
   */
  public static boolean homeIsFresh(RobotController rc) throws GameActionException {
    return isFresh(rc.getRoundNum(), rc.readSharedArray(STAMP_SLOT));
  }

  /** Publishes the primary home (slot 0) after king movement. Kings only. */
  public static void publish(RobotController rc) throws GameActionException {
    publishAtSlot(rc, 0);
  }

  /**
   * Publishes this king's coordinates into slot {@code slot} (0..MAX_KING_SLOTS-1) with tear-safe
   * zeroing of the stamp first. Engine 1.2.6 only permits kings to write shared memory.
   */
  public static void publishAtSlot(RobotController rc, int slot) throws GameActionException {
    if (slot < 0 || slot >= MAX_KING_SLOTS) {
      throw new IllegalArgumentException("Invalid king slot: " + slot);
    }
    int xIdx = slotX(slot);
    int yIdx = slotY(slot);
    int stampIdx = slotStamp(slot);
    // A bytecode pause between coordinate writes must not expose a mixed home as fresh.
    rc.writeSharedArray(stampIdx, 0);
    rc.writeSharedArray(xIdx, rc.getLocation().x);
    rc.writeSharedArray(yIdx, rc.getLocation().y);
    // Shared values are at most 1023. Two-round buckets fit all 2000 game rounds;
    // zero remains an unpublished marker, including when the king stands at (0,0).
    rc.writeSharedArray(stampIdx, rc.getRoundNum() / 2 + 1);
  }

  /** Marks a king slot unpublished, e.g. when a secondary king takes over slot 0. */
  public static void clearSlot(RobotController rc, int slot) throws GameActionException {
    if (slot < 0 || slot >= MAX_KING_SLOTS) {
      throw new IllegalArgumentException("Invalid king slot: " + slot);
    }
    rc.writeSharedArray(slotStamp(slot), 0);
  }

  /** Checks that a king's last publication still owns its slot after a missed turn. */
  static boolean ownsSlot(RobotController rc, int slot, int stamp, MapLocation location)
      throws GameActionException {
    int round = rc.getRoundNum();
    return rc.readSharedArray(slotStamp(slot)) == stamp
        && rc.readSharedArray(slotX(slot)) == location.x
        && rc.readSharedArray(slotY(slot)) == location.y
        && rc.getRoundNum() == round;
  }

  /**
   * Finds the first secondary slot (1..MAX_KING_SLOTS-1) whose stamp is not fresh, or -1 if all
   * secondary slots are currently claimed by live kings.
   */
  public static int claimSecondarySlot(RobotController rc) throws GameActionException {
    int round = rc.getRoundNum();
    for (int slot = 1; slot < MAX_KING_SLOTS; slot++) {
      if (!isFresh(round, rc.readSharedArray(slotStamp(slot)))) {
        return slot;
      }
    }
    return -1;
  }

  /**
   * Returns the nearest fresh, valid friendly king across all published slots, or null. A visible
   * tile takes precedence over the broadcast; a cross-round pause discards the snapshot.
   */
  public static MapLocation read(RobotController rc) throws GameActionException {
    int round = rc.getRoundNum();
    MapLocation here = rc.getLocation();
    MapLocation best = null;
    int bestDist = Integer.MAX_VALUE;
    for (int slot = 0; slot < MAX_KING_SLOTS; slot++) {
      MapLocation candidate = readSlot(rc, slot, round);
      if (candidate != null) {
        int dist = here.distanceSquaredTo(candidate);
        if (dist < bestDist) {
          bestDist = dist;
          best = candidate;
        }
      }
    }
    // A paused reader can resume after a king starts another publication. Discard that read.
    return rc.getRoundNum() == round ? best : null;
  }

  /**
   * Returns whether any fresh published king other than {@code excludeSlot} is within
   * {@code radiusSquared} of {@code target}. Used for rally-overlap avoidance.
   */
  public static boolean otherKingNear(
      RobotController rc, MapLocation target, int excludeSlot, int radiusSquared)
      throws GameActionException {
    int round = rc.getRoundNum();
    for (int slot = 0; slot < MAX_KING_SLOTS; slot++) {
      if (slot == excludeSlot) {
        continue;
      }
      MapLocation other = readSlotRaw(rc, slot, round);
      if (other != null && other.distanceSquaredTo(target) <= radiusSquared) {
        return rc.getRoundNum() == round;
      }
    }
    return false;
  }

  /**
   * Returns whether any fresh published king with a lower slot index than {@code mySlot} (or any
   * published king when {@code mySlot < 0}) is within {@code radiusSquared} of {@code target}.
   * Asymmetric tie-breaking prevents two secondary kings near the same mine from both abandoning
   * it.
   */
  public static boolean higherPriorityKingNear(
      RobotController rc, MapLocation target, int mySlot, int radiusSquared)
      throws GameActionException {
    int round = rc.getRoundNum();
    int limit = mySlot < 0 ? MAX_KING_SLOTS : Math.min(mySlot, MAX_KING_SLOTS);
    for (int slot = 0; slot < limit; slot++) {
      MapLocation other = readSlotRaw(rc, slot, round);
      if (other != null && other.distanceSquaredTo(target) <= radiusSquared) {
        return rc.getRoundNum() == round;
      }
    }
    return false;
  }

  /**
   * Returns the nearest fresh published king other than {@code excludeSlot}, or null if none.
   */
  public static MapLocation nearestOtherKing(RobotController rc, int excludeSlot)
      throws GameActionException {
    int round = rc.getRoundNum();
    MapLocation here = rc.getLocation();
    MapLocation best = null;
    int bestDist = Integer.MAX_VALUE;
    for (int slot = 0; slot < MAX_KING_SLOTS; slot++) {
      if (slot == excludeSlot) {
        continue;
      }
      MapLocation other = readSlotRaw(rc, slot, round);
      if (other != null) {
        int dist = here.distanceSquaredTo(other);
        if (dist < bestDist) {
          bestDist = dist;
          best = other;
        }
      }
    }
    return rc.getRoundNum() == round ? best : null;
  }

  
  /**
   * Records that this team has promoted a Baby Rat. Call it right after becomeRatKing: the robot
   * is a king from that moment, which the engine requires for shared-memory writes.
   */
  public static void recordPromotion(RobotController rc) throws GameActionException {
    int count = earlyPromotionCount(rc);
    rc.writeSharedArray(EARLY_PROMOTION_COUNT_SLOT, Math.min(EARLY_PROMOTION_LIMIT, count + 1));
    rc.writeSharedArray(PROMOTION_SLOT, 1);
    // Require a fresh king decision before gathering workers for the next formation.
    publishPromotionFunding(rc, false);
    publishRally(rc, null);
  }

  /** Returns whether the two-promotion early expansion budget has room left. */
  public static boolean earlyPromotionAvailable(RobotController rc) throws GameActionException {
    return earlyPromotionCount(rc) < EARLY_PROMOTION_LIMIT;
  }

  private static int earlyPromotionCount(RobotController rc) throws GameActionException {
    int count = rc.readSharedArray(EARLY_PROMOTION_COUNT_SLOT);
    // A saved legacy early marker counts as one; its late marker does not count as early.
    return count == 0 && rc.readSharedArray(PROMOTION_SLOT) == 1 ? 1 : count;
  }

  /** Publishes whether this king's recent income could feed another king. Kings only. */
  public static void publishPromotionFunding(RobotController rc, boolean funded)
      throws GameActionException {
    rc.writeSharedArray(FUNDING_SLOT, funded ? rc.getRoundNum() / 2 + 1 : 0);
  }

  /** Returns whether a king recently reported income that could feed another king. */
  public static boolean promotionFunded(RobotController rc) throws GameActionException {
    return isFresh(rc.getRoundNum(), rc.readSharedArray(FUNDING_SLOT));
  }

  /**
   * Publishes the centre of a passable 3x3 where workers gather to form another king. Tear-safe:
   * zeroes X before updating Y and writing X so a bytecode pause never exposes mixed coordinates.
   */
  public static void publishRally(RobotController rc, MapLocation centre)
      throws GameActionException {
    if (centre == null) {
      rc.writeSharedArray(RALLY_X_SLOT, 0);
      rc.writeSharedArray(RALLY_Y_SLOT, 0);
      return;
    }
    rc.writeSharedArray(RALLY_X_SLOT, 0);
    rc.writeSharedArray(RALLY_Y_SLOT, centre.y + 1);
    rc.writeSharedArray(RALLY_X_SLOT, centre.x + 1);
  }

  /** Returns the published rally centre, or null when unpublished, out of bounds, or torn. */
  public static MapLocation readRally(RobotController rc) throws GameActionException {
    int round = rc.getRoundNum();
    int x = rc.readSharedArray(RALLY_X_SLOT);
    if (x == 0) {
      return null;
    }
    int y = rc.readSharedArray(RALLY_Y_SLOT);
    if (y == 0 || x - 1 >= rc.getMapWidth() || y - 1 >= rc.getMapHeight()
        || rc.getRoundNum() != round) {
      return null;
    }
    return new MapLocation(x - 1, y - 1);
  }

  /** Called each turn by a king that does not own the home signal. */
  public static void publishSecondKing(RobotController rc) throws GameActionException {
    rc.writeSharedArray(SECOND_KING_SLOT, rc.getRoundNum() / 2 + 1);
  }

  /** Clears SECOND_KING_SLOT when a secondary king becomes the sole living king in slot 0. */
  public static void clearSecondKing(RobotController rc) throws GameActionException {
    rc.writeSharedArray(SECOND_KING_SLOT, 0);
  }

  /** Returns whether a second king reported itself within the freshness window. */
  public static boolean secondKingAlive(RobotController rc) throws GameActionException {
    return isFresh(rc.getRoundNum(), rc.readSharedArray(SECOND_KING_SLOT));
  }

  /** Records a promotion in the late window; workers then stop gathering at the king. */
  public static void recordLatePromotion(RobotController rc) throws GameActionException {
    rc.writeSharedArray(PROMOTION_SLOT, LATE_PROMOTION);
  }

  /** Returns whether a Baby Rat became a king during the late promotion window. */
  public static boolean latePromotionRecorded(RobotController rc) throws GameActionException {
    return rc.readSharedArray(PROMOTION_SLOT) == LATE_PROMOTION;
  }

  //PRIVATE METHODS
  private static int slotX(int slot) {
    return slot == 0 ? X_SLOT : EXTRA_KING_BASE_SLOT + (slot - 1) * EXTRA_KING_STRIDE;
  }

  private static int slotY(int slot) {
    return slot == 0 ? Y_SLOT : EXTRA_KING_BASE_SLOT + (slot - 1) * EXTRA_KING_STRIDE + 1;
  }

  private static int slotStamp(int slot) {
    return slot == 0 ? STAMP_SLOT : EXTRA_KING_BASE_SLOT + (slot - 1) * EXTRA_KING_STRIDE + 2;
  }

  private static MapLocation readSlotRaw(RobotController rc, int slot, int round)
      throws GameActionException {
    int stamp = rc.readSharedArray(slotStamp(slot));
    if (stamp == 0 || !isFresh(round, stamp)) {
      return null;
    }
    int x = rc.readSharedArray(slotX(slot));
    int y = rc.readSharedArray(slotY(slot));
    if (x >= rc.getMapWidth() || y >= rc.getMapHeight()) {
      return null;
    }
    return new MapLocation(x, y);
  }

  private static MapLocation readSlot(RobotController rc, int slot, int round)
      throws GameActionException {
    MapLocation location = readSlotRaw(rc, slot, round);
    if (location == null) {
      return null;
    }
    if (rc.canSenseLocation(location)) {
      RobotInfo robot = rc.senseRobotAtLocation(location);
      location = robot != null && robot.getTeam() == rc.getTeam()
              && robot.getType() == UnitType.RAT_KING
          ? robot.getLocation() : null;
    }
    return location;
  }

  private static boolean isFresh(int round, int stamp) {
    if (stamp == 0) {
      return false;
    }
    int age = round - 2 * (stamp - 1);
    return age >= 0 && age <= MAX_AGE_ROUNDS;
  }

  private KingSignal() {}
}
