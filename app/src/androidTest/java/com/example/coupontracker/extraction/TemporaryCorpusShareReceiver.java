package com.example.coupontracker.extraction;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

public final class TemporaryCorpusShareReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        try {
            String action = intent.getAction();
            if (!TemporaryCorpusFixtureContract.ACTION_SEND.equals(action) &&
                    !TemporaryCorpusFixtureContract.ACTION_VERIFY.equals(action)) return;
            String name = intent.getStringExtra(TemporaryCorpusFixtureContract.EXTRA_FIXTURE);
            String expectedHash = intent.getStringExtra(TemporaryCorpusFixtureContract.EXTRA_SHA256);
            TemporaryCorpusFixtureContract.validate(context, name, expectedHash);
            Uri uri = TemporaryCorpusFixtureContract.uri(name);
            String providerHash = TemporaryCorpusFixtureContract.sha256(
                    context.getContentResolver().openInputStream(uri));
            if (!expectedHash.equals(providerHash)) throw new SecurityException("Provider hash mismatch");
            if (TemporaryCorpusFixtureContract.ACTION_VERIFY.equals(action)) {
                Log.i("TemporaryCorpusFeeder", "TEMP_CORPUS_PROVIDER_READY fixture=" + name +
                        " sha256=" + providerHash + " uri=" + uri);
                setResultCode(Activity.RESULT_OK);
                return;
            }
            context.grantUriPermission(
                    TemporaryCorpusFixtureContract.TARGET_PACKAGE,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Log.i("TemporaryCorpusFeeder", "TEMP_CORPUS_GRANT fixture=" + name +
                    " sha256=" + providerHash + " uri=" + uri);
            setResultCode(Activity.RESULT_OK);
        } catch (Exception error) {
            throw new IllegalStateException("Temporary corpus dispatch failed", error);
        }
    }
}
