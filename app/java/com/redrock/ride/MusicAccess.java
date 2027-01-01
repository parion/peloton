package com.redrock.ride;

import android.service.notification.NotificationListenerService;

/** Android lets an app see and control what other apps play only if it has notification access. This is that access and nothing
 *  else: it does not look at any notification. See Music. */
public class MusicAccess extends NotificationListenerService { }
