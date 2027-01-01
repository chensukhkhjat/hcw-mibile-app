/**
 * Honest Chain World (HCW) - Server Auto-Mining Rules
 * Creator: Chen Sukh Kurdiya Pawa
 * Genesis / Launch Date: 3 January 2027
 * 
 * Core Rules:
 * 1. 50 Mins Active Mining + 10 Mins Mandatory Break (Every Hour, 24x7)
 * 2. Background Server Mining: Continues even if mobile app or internet is closed
 * 3. 24-Hour Check-In Rule: User must open app at least once every 24 hours to keep mining active
 * 4. 4-Year Halving & 100-Block Maturity (1000 Mins)
 */

const HCW_CONSTANTS = {
  MAX_SUPPLY: 21000000,               // 2,10,00,000 (2 Crore 10 Lakh) Max Supply
  GENESIS_TIMESTAMP_MS: new Date("2027-01-03T00:00:00Z").getTime(),
  FOUR_YEARS_MS: 4 * 365.25 * 24 * 60 * 60 * 1000,
  CYCLE_MINUTES: 60,                  // 1 Hour Total Cycle
  ACTIVE_MINING_MINUTES: 50,          // 50 Minutes Mining
  BREAK_MINUTES: 10,                  // 10 Minutes Break (4 Hours/Day Rest)
  MATURITY_MINUTES: 1000,             // 100 Blocks Maturity (100 * 10 mins)
  CHECKIN_LIMIT_MS: 24 * 60 * 60 * 1000, // 24 Hours Check-in Window
  BASE_BLOCK_REWARD: 50               // Initial 50 HCW per 10-min block
};

// 1. Calculate 4-Year Halving Block Reward
function getCurrentBlockReward() {
  const now = Date.now();
  if (now < HCW_CONSTANTS.GENESIS_TIMESTAMP_MS) {
    return HCW_CONSTANTS.BASE_BLOCK_REWARD;
  }
  const halvingEras = Math.floor((now - HCW_CONSTANTS.GENESIS_TIMESTAMP_MS) / HCW_CONSTANTS.FOUR_YEARS_MS);
  return HCW_CONSTANTS.BASE_BLOCK_REWARD / Math.pow(2, halvingEras);
}

// 2. Calculate Per-Minute User Reward Rate
function getPerMinuteUserRate(totalActiveUsers = 1000) {
  const safeUsers = Math.max(1, totalActiveUsers);
  const blockReward = getCurrentBlockReward();
  const rewardPerMinutePool = blockReward / 10;
  return rewardPerMinutePool / safeUsers;
}

// 3. Calculate User's Live Status, Background Mining & 24h Check-in
function calculateUserMining(startTimeMs, lastCheckInMs, totalActiveUsers = 1000) {
  const nowMs = Date.now();

  // Check if 24 hours passed without opening app
  const effectiveEndMs = Math.min(nowMs, lastCheckInMs + HCW_CONSTANTS.CHECKIN_LIMIT_MS);
  const isExpiredCheckIn = nowMs > (lastCheckInMs + HCW_CONSTANTS.CHECKIN_LIMIT_MS);

  const totalElapsedMins = Math.floor((effectiveEndMs - startTimeMs) / (1000 * 60));

  if (totalElapsedMins < 0) {
    return { status: "WAITING", maturedCoins: 0, pendingCoins: 0 };
  }

  // Current Hour Status (0-49 = MINING, 50-59 = BREAK, or PAUSED if 24h missed)
  const minuteInHour = Math.floor((nowMs - startTimeMs) / (1000 * 60)) % HCW_CONSTANTS.CYCLE_MINUTES;
  const isBreak = minuteInHour >= HCW_CONSTANTS.ACTIVE_MINING_MINUTES;

  let status = isBreak ? "BREAK" : "MINING";
  if (isExpiredCheckIn) {
    status = "PAUSED_NEED_CHECKIN"; // Mining paused until user opens app
  }

  const remainingMinutesInPhase = isBreak ? (60 - minuteInHour) : (50 - minuteInHour);

  // 100-Block Maturity Filter
  const maturityCutoffMins = Math.max(0, totalElapsedMins - HCW_CONSTANTS.MATURITY_MINUTES);

  // Count only 50 active minutes per hour
  const getActiveMins = (mins) => {
    const fullHours = Math.floor(mins / 60);
    const currentHourActiveMins = Math.min(HCW_CONSTANTS.ACTIVE_MINING_MINUTES, mins % 60);
    return (fullHours * HCW_CONSTANTS.ACTIVE_MINING_MINUTES) + currentHourActiveMins;
  };

  const totalActiveMins = getActiveMins(totalElapsedMins);
  const maturedActiveMins = getActiveMins(maturityCutoffMins);
  const pendingActiveMins = totalActiveMins - maturedActiveMins;

  const ratePerMin = getPerMinuteUserRate(totalActiveUsers);

  return {
    project: "Honest Chain World (HCW)",
    rule: "50 Mins Mining + 10 Mins Break (24x7 Server Background)",
    status: status, // "MINING", "BREAK", or "PAUSED_NEED_CHECKIN"
    backgroundActive: !isExpiredCheckIn,
    remainingMinutesInPhase: remainingMinutesInPhase,
    maturedCoins: Number((maturedActiveMins * ratePerMin).toFixed(6)),
    pendingCoins: Number((pendingActiveMins * ratePerMin).toFixed(6)),
    currentRatePerMinute: Number(ratePerMin.toFixed(6))
  };
}

module.exports = { HCW_CONSTANTS, calculateUserMining };
