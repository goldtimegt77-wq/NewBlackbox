package top.niunaijun.blackbox.utils;

import android.os.Bundle;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;

/** ID virtual yang tetap, berbeda untuk tiap kombinasi ruang + aplikasi. */
public final class VirtualDeviceId {
    private static final String TAG = "VirtualDeviceId";
    private static String sSeed;

    private static synchronized String seed() {
        if (sSeed != null) return sSeed;
        String pkg = BActivityThread.getAppPackageName();
        int userId = BActivityThread.getUserId();
        File dir = new File(BEnvironment.getUserDir(userId), ".vdevice");
        dir.mkdirs();
        // Kunci file supaya beberapa proses aplikasi tidak membuat ID berbeda
        try (RandomAccessFile file = new RandomAccessFile(new File(dir, String.valueOf(pkg)), "rw")) {
            file.getChannel().lock();
            String value = file.readLine();
            if (value == null || value.length() != 32) {
                value = UUID.randomUUID().toString().replace("-", "");
                file.setLength(0);
                file.seek(0);
                file.writeBytes(value);
            }
            sSeed = value;
        } catch (Exception e) {
            Slog.w(TAG, "Gagal menyimpan ID: " + e.getMessage());
            return userId + ":" + pkg; // cadangan, tetap berbeda per salinan
        }
        return sSeed;
    }

    private static byte[] hash(String kind) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest((seed() + ":" + kind).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(String kind, int length) {
        StringBuilder sb = new StringBuilder();
        for (byte b : hash(kind)) sb.append(String.format("%02x", b & 0xff));
        return sb.substring(0, length);
    }

    private static String digits(String kind, int length) {
        byte[] h = hash(kind);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) sb.append((h[i] & 0xff) % 10);
        return sb.toString();
    }

    public static String androidId() { return hex("android_id", 16); }

    public static String serial() { return hex("serial", 16); }

    public static String meid() { return hex("meid", 14); }

    public static String subscriberId() { return digits("imsi", 15); }

    /** 15 digit dengan digit pemeriksa Luhn. */
    public static String imei(int slot) {
        String body = digits("imei" + slot, 14);
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int d = body.charAt(i) - '0';
            if (i % 2 == 1) d = d * 2 > 9 ? d * 2 - 9 : d * 2;
            sum += d;
        }
        return body + (10 - sum % 10) % 10;
    }

    /** Mengganti hasil Settings.Secure.ANDROID_ID di dalam aplikasi salinan. */
    public static Object patchSettingsResult(Object[] args, Object result) {
        if (args == null || !(result instanceof Bundle)
                || BActivityThread.getAppPackageName() == null) {
            return result;
        }
        // Posisi parameter "call" di IContentProvider berbeda-beda antar versi Android
        // (ada tidaknya callingPkg/attributionTag), jadi cukup cari kunci "android_id"
        // di mana pun posisinya, tanpa bergantung pada parameter yang mendahuluinya.
        for (Object arg : args) {
            if ("android_id".equals(arg)) {
                Bundle copy = new Bundle((Bundle) result);
                copy.putString("value", androidId());
                return copy;
            }
        }
        return result;
    }
}
