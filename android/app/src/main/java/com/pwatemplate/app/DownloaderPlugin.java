package com.pwatemplate.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

@CapacitorPlugin(
    name = "Downloader",
    permissions = {
        @Permission(strings = { Manifest.permission.POST_NOTIFICATIONS }, alias = "notifications")
    }
)
public class DownloaderPlugin extends Plugin {

    private static final String CHANNEL_ID = "apk-downloads";
    private String pendingFileUri;
    private String pendingFileName;

    @PluginMethod
    public void download(PluginCall call) {
        String url = call.getString("url");
        String fileName = call.getString("fileName");
        String token = call.getString("token");

        if (url == null) {
            call.reject("URL is required");
            return;
        }
        if (fileName == null || fileName.isEmpty()) {
            fileName = "app.apk";
        }

        String fName = fileName;
        new Thread(() -> {
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                URL downloadUrl = new URL(url);
                conn = (HttpURLConnection) downloadUrl.openConnection();
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36");
                conn.setRequestProperty("Accept", "application/octet-stream");
                if (token != null && !token.isEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer " + token);
                }
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                conn.connect();

                int responseCode = conn.getResponseCode();
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    call.reject("HTTP " + responseCode);
                    return;
                }

                in = conn.getInputStream();

                Context ctx = getContext();
                Uri fileUri;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    fileUri = saveViaMediaStore(ctx, in, fName);
                } else {
                    fileUri = saveViaLegacyFile(ctx, in, fName);
                }

                pendingFileUri = fileUri.toString();
                pendingFileName = fName;

                getActivity().runOnUiThread(() -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                != PackageManager.PERMISSION_GRANTED) {
                            requestPermissionForAlias("notifications", call, "onPermissionResult");
                            return;
                        }
                    }
                    createNotificationChannel(ctx);
                    showInstallNotification(ctx, fileUri, fName);
                    resolveSuccess(call, fileUri.toString(), fName);
                });
            } catch (Exception e) {
                call.reject("Download failed: " + e.getMessage());
            } finally {
                if (in != null) {
                    try { in.close(); } catch (Exception ignored) {}
                }
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }).start();
    }

    @PermissionCallback
    public void onPermissionResult(PluginCall call) {
        Context ctx = getContext();
        if (pendingFileUri != null) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                            == PackageManager.PERMISSION_GRANTED) {
                createNotificationChannel(ctx);
                showInstallNotification(ctx, Uri.parse(pendingFileUri), pendingFileName);
            }
            resolveSuccess(call, pendingFileUri, pendingFileName);
            pendingFileUri = null;
            pendingFileName = null;
        } else {
            call.resolve(new JSObject());
        }
    }

    private void resolveSuccess(PluginCall call, String fileUri, String fileName) {
        JSObject result = new JSObject();
        result.put("success", true);
        result.put("fileName", fileName);
        result.put("fileUri", fileUri);
        call.resolve(result);
    }

    private Uri saveViaMediaStore(Context ctx, InputStream in, String fileName) throws Exception {
        ContentResolver resolver = ctx.getContentResolver();
        String selection = MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?";
        String[] selArgs = new String[]{fileName, Environment.DIRECTORY_DOWNLOADS + "/"};
        try (android.database.Cursor cursor = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Downloads._ID}, selection, selArgs, null)) {
            while (cursor != null && cursor.moveToNext()) {
                long id = cursor.getLong(0);
                resolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null);
            }
        }

        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.Downloads.IS_PENDING, 1);

        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new Exception("Cannot create file in Downloads");

        try (OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) throw new Exception("Cannot open output stream");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }

        values.clear();
        values.put(MediaStore.Downloads.IS_PENDING, 0);
        resolver.update(uri, values, null, null);
        return uri;
    }

    private Uri saveViaLegacyFile(Context ctx, InputStream in, String fileName) throws Exception {
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, fileName);
        int counter = 1;
        while (file.exists()) {
            String name;
            int dot = fileName.lastIndexOf('.');
            if (dot > 0) {
                name = fileName.substring(0, dot) + "_(" + counter + ")" + fileName.substring(dot);
            } else {
                name = fileName + "_(" + counter + ")";
            }
            file = new File(dir, name);
            counter++;
        }
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
        return FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", file);
    }

    private void createNotificationChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "APK Downloads", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("APK download completion notifications");
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(channel);
        }
    }

    private void showInstallNotification(Context ctx, Uri fileUri, String fileName) {
        Intent installIntent = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        installIntent.setData(fileUri);
        installIntent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);

        PendingIntent pendingIntent = PendingIntent.getActivity(
                ctx, 0, installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(ctx, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(ctx);
        }
        Notification notification = builder
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("APK ready to install")
                .setContentText(fileName)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build();

        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        nm.notify(1001, notification);
    }
}
