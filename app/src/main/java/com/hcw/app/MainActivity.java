package com.hcw.app;

import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends AppCompatActivity {

    private static final String SERVER_URL = "http://189.49.91.140:3000";
    private String userId;
    private TextView tvStatus, tvCoins;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvCoins = findViewById(R.id.tvCoins);
        Button btnStart = findViewById(R.id.btnStartMining);
        Button btnRefresh = findViewById(R.id.btnRefresh);

        userId = "HCW_" + Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);

        btnStart.setOnClickListener(v -> startOrCheckInMining());
        btnRefresh.setOnClickListener(v -> fetchLiveStatus());

        fetchLiveStatus();
    }

    private void startOrCheckInMining() {
        new Thread(() -> {
            try {
                URL url = new URL(SERVER_URL + "/api/start");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);

                String jsonInput = "{\"userId\":\"" + userId + "\"}";
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(jsonInput.getBytes("utf-8"));
                }

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "utf-8"));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) response.append(line);

                JSONObject json = new JSONObject(response.toString());
                String msg = json.optString("message", "24x7 Mining Active!");

                runOnUiThread(() -> {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                    fetchLiveStatus();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Server Connection Error", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void fetchLiveStatus() {
        new Thread(() -> {
            try {
                URL url = new URL(SERVER_URL + "/api/status/" + userId);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "utf-8"));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) response.append(line);

                JSONObject json = new JSONObject(response.toString());
                String status = json.optString("status", "MINING");
                int remMins = json.optInt("remainingMinutesInPhase", 50);
                double matured = json.optDouble("maturedCoins", 0.0);
                double pending = json.optDouble("pendingCoins", 0.0);

                runOnUiThread(() -> {
                    tvStatus.setText("Status: " + status + " (" + remMins + " mins left)");
                    tvCoins.setText(String.format("Matured HCW: %.6f\nPending (100-Block): %.6f", matured, pending));
                });
            } catch (Exception e) {
                runOnUiThread(() -> tvStatus.setText("Tap START to Begin 24x7 Mining"));
            }
        }).start();
    }
}
