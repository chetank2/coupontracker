package com.example.coupontracker.extraction;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;

final class TemporaryCorpusFixtureContract {
    static final String ACTION_SEND = "com.example.coupontracker.test.TEMPORARY_CORPUS_SEND";
    static final String ACTION_VERIFY = "com.example.coupontracker.test.TEMPORARY_CORPUS_VERIFY";
    static final String EXTRA_FIXTURE = "fixture";
    static final String EXTRA_SHA256 = "sha256";
    static final String AUTHORITY = "com.example.coupontracker.test.temporary-corpus-files";
    static final String TARGET_PACKAGE = "com.example.coupontracker";
    static final String TARGET_ACTIVITY = "com.example.coupontracker.ui.activity.MainActivity";

    private TemporaryCorpusFixtureContract() {}

    static String expectedHash(Context context, String name) {
        switch (name) {
            case "01_single_youtube.png":
                return "62e58c00c340c5749091c4f04eb8c321869e88ebb5cd23770b6c11b6bb2e7d75";
            case "02_multi_amazon.jpeg":
                return "6ae606f9832e32d681f3bb19e06dbfdb9d995286f6e611174f0bb67931d53356";
            case "03_multi_dark.jpeg":
                return "f6ef69381616d65a41c0d8bcc54ce0d88f95d10bbc36fab7da34093e36370c1e";
            default:
                String originalHash = OriginalCouponCorpusOracle.INSTANCE.expectedHash(context, name);
                if (originalHash != null) return originalHash;
                String derivativeHash = generatedDerivativeHash(context, name);
                if (derivativeHash != null) return derivativeHash;
                throw new IllegalArgumentException("Fixture is not allowlisted: " + name);
        }
    }

    private static String generatedDerivativeHash(Context context, String name) {
        if (name == null || !name.startsWith("metamorphic-") ||
                !name.matches("[A-Za-z0-9._-]+\\.(png|jpg|jpeg|webp)")) return null;
        try {
            File directory = new File(context.getFilesDir(), "temporary-corpus-input");
            File manifest = new File(directory, "metamorphic-device-manifest.json");
            if (!manifest.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile()) ||
                    !manifest.isFile()) return null;
            byte[] bytes = new byte[(int) manifest.length()];
            try (FileInputStream input = new FileInputStream(manifest)) {
                int offset = 0;
                while (offset < bytes.length) {
                    int read = input.read(bytes, offset, bytes.length - offset);
                    if (read < 0) break;
                    offset += read;
                }
                if (offset != bytes.length) throw new IllegalStateException("Derivative manifest truncated");
            }
            JSONObject root = new JSONObject(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            if (root.getInt("schemaVersion") != 1) return null;
            JSONArray derivatives = root.getJSONArray("derivatives");
            String matched = null;
            for (int index = 0; index < derivatives.length(); index++) {
                JSONObject row = derivatives.getJSONObject(index);
                if (!name.equals(row.getString("file"))) continue;
                String hash = row.getString("sha256");
                if (!hash.matches("[a-f0-9]{64}") || matched != null) {
                    throw new SecurityException("Invalid or duplicate derivative allowlist row: " + name);
                }
                matched = hash;
            }
            return matched;
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("Invalid derivative allowlist", error);
        }
    }

    static File validate(Context context, String name, String expectedHash) throws Exception {
        if (name == null || !name.matches("[A-Za-z0-9._-]+\\.(png|jpg|jpeg|webp)")) {
            throw new IllegalArgumentException("Unsafe fixture name: " + name);
        }
        if (!expectedHash(context, name).equals(expectedHash)) {
            throw new IllegalArgumentException("Fixture hash is not allowlisted: " + name);
        }
        File directory = new File(context.getFilesDir(), "temporary-corpus-input");
        File file = new File(directory, name);
        if (!file.getCanonicalFile().getParentFile().equals(directory.getCanonicalFile())) {
            throw new SecurityException("Fixture escaped staging directory");
        }
        if (!file.isFile()) throw new IllegalStateException("Missing staged fixture: " + file);
        String actualHash = sha256(new FileInputStream(file));
        if (!actualHash.equals(expectedHash)) {
            throw new SecurityException("Fixture hash mismatch: " + name);
        }
        return file;
    }

    static Uri uri(String name) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(name).build();
    }

    static String sha256(java.io.InputStream input) throws Exception {
        try (java.io.InputStream stream = input) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) >= 0) digest.update(buffer, 0, count);
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) result.append(String.format("%02x", value));
            return result.toString();
        }
    }
}
