const express = require('express');
const sqlite3 = require('sqlite3').verbose();
const { calculateUserMining } = require('./miningRules');

const app = express();
app.use(express.json());

// Permanent SQLite Database
const db = new sqlite3.Database('./hcw_mining.db');
db.run(`CREATE TABLE IF NOT EXISTS miners (
  userId TEXT PRIMARY KEY,
  startTime INTEGER NOT NULL,
  lastCheckIn INTEGER NOT NULL
)`);

// API 1: Start Mining or Daily 24-Hour Check-In
app.post('/api/start', (req, res) => {
  const { userId } = req.body;
  if (!userId) return res.status(400).json({ error: "userId required" });

  const now = Date.now();
  db.get(`SELECT * FROM miners WHERE userId = ?`, [userId], (err, row) => {
    if (err) return res.status(500).json({ error: err.message });

    if (!row) {
      // New user starts 24x7 server mining
      db.run(`INSERT INTO miners (userId, startTime, lastCheckIn) VALUES (?, ?, ?)`, [userId, now, now], (err) => {
        if (err) return res.status(500).json({ error: err.message });
        res.json({
          project: "Honest Chain World (HCW)",
          message: "24x7 Server Background Mining Started (50m Work + 10m Break)",
          userId: userId
        });
      });
    } else {
      // Existing user refreshes 24-hour check-in timer
      db.run(`UPDATE miners SET lastCheckIn = ? WHERE userId = ?`, [now, userId], (err) => {
        if (err) return res.status(500).json({ error: err.message });
        res.json({
          project: "Honest Chain World (HCW)",
          message: "Daily Check-In Confirmed! 24x7 Mining Active.",
          userId: userId
        });
      });
    }
  });
});

// API 2: Get Live Status (Works even after app was closed)
app.get('/api/status/:userId', (req, res) => {
  db.get(`SELECT COUNT(*) as totalUsers FROM miners`, [], (err, countRow) => {
    const activeUsers = countRow ? countRow.totalUsers : 1;

    db.get(`SELECT startTime, lastCheckIn FROM miners WHERE userId = ?`, [req.params.userId], (err, row) => {
      if (err) return res.status(500).json({ error: err.message });
      if (!row) return res.status(404).json({ error: "User not registered for mining" });

      const stats = calculateUserMining(row.startTime, row.lastCheckIn, activeUsers);
      res.json({
        userId: req.params.userId,
        totalNetworkMiners: activeUsers,
        ...stats
      });
    });
  });
});

app.listen(3000, () => {
  console.log("HCW 24x7 Background Server Miner running on Port 3000");
});
