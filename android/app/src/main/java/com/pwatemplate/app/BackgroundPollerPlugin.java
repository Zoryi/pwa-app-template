package com.pwatemplate.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

@CapacitorPlugin(name = "BackgroundPoller")
public class BackgroundPollerPlugin extends Plugin {

  private static final String PREFS_NAME = "BackgroundPollerPrefs";
  private static final String KEY_TRACKED = "tracked";
  private static final String CHANNEL_ID = "pwa-build-status";
  private static final long POLL_INTERVAL_MS = 30 * 1000;

  private HandlerThread handlerThread;
  private Handler backgroundHandler;
  private Runnable poller;

  @PluginMethod
  public void startTracking(PluginCall call) {
    String repo = call.getString("repo");
    String owner = call.getString("owner");
    String token = call.getString("token");
    String appName = call.getString("appName");
    String branch = call.getString("branch");
    boolean isEdit = call.getBoolean("isEdit", false);

    if (repo == null || owner == null || token == null || appName == null) {
      call.reject("Missing required parameters");
      return;
    }

    Context ctx = getContext();
    SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

    try {
      JSONArray tracked = new JSONArray(prefs.getString(KEY_TRACKED, "[]"));
      JSONArray deduped = new JSONArray();
      for (int i = 0; i < tracked.length(); i++) {
        JSONObject existing = tracked.getJSONObject(i);
        if (!existing.getString("repo").equals(repo)) {
          deduped.put(existing);
        }
      }
      JSONObject entry = new JSONObject();
      entry.put("repo", repo);
      entry.put("owner", owner);
      entry.put("token", token);
      entry.put("appName", appName);
      entry.put("branch", branch != null ? branch : "");
      entry.put("isEdit", isEdit);
      entry.put("ignoredRunId", call.getString("ignoredRunId", ""));
      entry.put("dispatchedAt", call.getString("dispatchedAt", ""));
      deduped.put(entry);
      prefs.edit().putString(KEY_TRACKED, deduped.toString()).apply();

      startPoller(ctx);
      call.resolve();
    } catch (Exception e) {
      call.reject(e.getMessage());
    }
  }

  @PluginMethod
  public void stopTracking(PluginCall call) {
    String repo = call.getString("repo");
    Context ctx = getContext();
    SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

    try {
      JSONArray tracked = new JSONArray(prefs.getString(KEY_TRACKED, "[]"));
      JSONArray updated = new JSONArray();
      for (int i = 0; i < tracked.length(); i++) {
        JSONObject entry = tracked.getJSONObject(i);
        if (!entry.getString("repo").equals(repo)) {
          updated.put(entry);
        }
      }
      prefs.edit().putString(KEY_TRACKED, updated.toString()).apply();

      if (updated.length() == 0) {
        stopPoller();
      }
      call.resolve();
    } catch (Exception e) {
      call.reject(e.getMessage());
    }
  }

  private synchronized void startPoller(Context ctx) {
    if (poller != null) return;

    handlerThread = new HandlerThread("BackgroundPoller");
    handlerThread.start();
    backgroundHandler = new Handler(handlerThread.getLooper());

    poller = new Runnable() {
      @Override
      public void run() {
        try {
          checkBuilds();
        } catch (Exception ignored) {}
        if (poller != null) {
          backgroundHandler.postDelayed(this, POLL_INTERVAL_MS);
        }
      }
    };
    backgroundHandler.postDelayed(poller, POLL_INTERVAL_MS);
  }

  private synchronized void stopPoller() {
    if (poller != null) {
      backgroundHandler.removeCallbacks(poller);
      poller = null;
    }
    if (handlerThread != null) {
      handlerThread.quit();
      handlerThread = null;
    }
    backgroundHandler = null;
  }

  private void checkBuilds() {
    Context ctx = getContext();
    SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

    try {
      String raw = prefs.getString(KEY_TRACKED, "[]");
      JSONArray tracked = new JSONArray(raw);
      if (tracked.length() == 0) return;

      JSONArray remaining = new JSONArray();
      boolean changed = false;

      for (int i = 0; i < tracked.length(); i++) {
        JSONObject entry = tracked.getJSONObject(i);
        String repo = entry.getString("repo");
        String owner = entry.optString("owner", "");
        String token = entry.getString("token");
        String appName = entry.getString("appName");
        String branch = entry.optString("branch", "");
        String ignoredRunId = entry.optString("ignoredRunId", "");
        String dispatchedAt = entry.optString("dispatchedAt", "");

        String conclusion = getLatestRunConclusion(owner, repo, token, branch, ignoredRunId, dispatchedAt);
        if (conclusion == null) {
          remaining.put(entry);
          continue;
        }

        changed = true;
        boolean success = "success".equals(conclusion);
        showNotification(ctx, appName, repo, success);
      }

      if (changed) {
        prefs.edit().putString(KEY_TRACKED, remaining.toString()).apply();
        if (remaining.length() == 0) {
          stopPoller();
        }
      }
    } catch (Exception ignored) {}
  }

  private String getLatestRunConclusion(String owner, String repo, String token, String branch, String ignoredRunId, String dispatchedAtStr) {
    HttpURLConnection conn = null;
    try {
      String urlStr = "https://api.github.com/repos/" + owner + "/" + repo
          + "/actions/runs?per_page=10";
      if (!branch.isEmpty()) {
        urlStr += "&branch=" + URLEncoder.encode(branch, "UTF-8");
      }

      URL url = new URL(urlStr);
      conn = (HttpURLConnection) url.openConnection();
      conn.setRequestProperty("Authorization", "Bearer " + token);
      conn.setRequestProperty("Accept", "application/vnd.github+json");
      conn.setConnectTimeout(15000);
      conn.setReadTimeout(15000);

      int code = conn.getResponseCode();
      if (code != 200) return null;

      BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
      StringBuilder sb = new StringBuilder();
      String line;
      while ((line = reader.readLine()) != null) sb.append(line);
      reader.close();

      long dispatchedAt = 0;
      if (dispatchedAtStr != null && !dispatchedAtStr.isEmpty()) {
        dispatchedAt = Long.parseLong(dispatchedAtStr);
      }

      JSONObject json = new JSONObject(sb.toString());
      JSONArray runs = json.getJSONArray("workflow_runs");
      for (int i = 0; i < runs.length(); i++) {
        JSONObject run = runs.getJSONObject(i);
        String runId = run.optString("id", "");
        if (!ignoredRunId.isEmpty() && runId.equals(ignoredRunId)) continue;
        String status = run.optString("status", "");
        if (!"completed".equals(status)) continue;
        if (dispatchedAt > 0) {
          String createdAt = run.optString("created_at", "");
          long created = parseIsoDate(createdAt);
          if (created < dispatchedAt) continue;
        }
        return run.optString("conclusion", "");
      }
      return null;
    } catch (Exception e) {
      return null;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  private long parseIsoDate(String isoDate) {
    try {
      SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
      sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
      Date date = sdf.parse(isoDate);
      return date.getTime();
    } catch (Exception e) {
      return 0;
    }
  }

  private void showNotification(Context ctx, String appName, String repo, boolean success) {
    createChannel(ctx);

    String body = success
        ? "Build termin\u00e9 avec succ\u00e8s \u2713"
        : "Build \u00e9chou\u00e9 \u274c";

    Notification.Builder builder;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      builder = new Notification.Builder(ctx, CHANNEL_ID);
    } else {
      builder = new Notification.Builder(ctx);
    }

    Intent intent = new Intent(ctx, MainActivity.class);
    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    PendingIntent pendingIntent = PendingIntent.getActivity(
        ctx, 0, intent,
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
    );

    Notification notification = builder
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(appName)
        .setContentText(body)
        .setContentIntent(pendingIntent)
        .setAutoCancel(true)
        .build();

    NotificationManager nm = ctx.getSystemService(NotificationManager.class);
    nm.notify(Math.abs(repo.hashCode()), notification);
  }

  private void createChannel(Context ctx) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel channel = new NotificationChannel(
          CHANNEL_ID, "Statut du build", NotificationManager.IMPORTANCE_DEFAULT);
      channel.setDescription("Notifications de statut des builds");
      NotificationManager nm = ctx.getSystemService(NotificationManager.class);
      nm.createNotificationChannel(channel);
    }
  }
}
