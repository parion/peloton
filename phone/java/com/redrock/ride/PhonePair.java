package com.redrock.ride;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Takes the companion's address and the phone's key from scripts/pair-phone.sh. */
public final class PhonePair extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String url = i.getStringExtra("url"), key = i.getStringExtra("key"); if (url == null || key == null) return;
        PhoneSync.cfg(c).edit().putString("backup_url", url).putString("backup_key", key).commit();
        setResultData("paired");
    }
}
