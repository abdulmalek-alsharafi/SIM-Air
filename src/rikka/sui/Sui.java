/*
 * Copyright (c) 2021 RikkaW (RikkaApps/Shizuku-API)
 * Source: https://github.com/RikkaApps/Shizuku-API
 * SPDX-License-Identifier: MIT
 * See NOTICE in the project root for full license text.
 */
package rikka.sui;

import android.os.IBinder;
import android.os.Parcel;
import rikka.shizuku.Shizuku;
import rikka.shizuku.SystemServiceHelper;

/* loaded from: classes.dex */
public class Sui {
    private static final int BRIDGE_ACTION_GET_BINDER = 2;
    private static final String BRIDGE_SERVICE_DESCRIPTOR = "android.app.IActivityManager";
    private static final String BRIDGE_SERVICE_NAME = "activity";
    private static final int BRIDGE_TRANSACTION_CODE = 1599296841;
    private static boolean isSui;

    private static IBinder requestBinder() {
        IBinder systemService = SystemServiceHelper.getSystemService(BRIDGE_SERVICE_NAME);
        if (systemService == null) {
            return null;
        }
        Parcel parcelObtain = Parcel.obtain();
        Parcel parcelObtain2 = Parcel.obtain();
        try {
            parcelObtain.writeInterfaceToken(BRIDGE_SERVICE_DESCRIPTOR);
            parcelObtain.writeInt(2);
            systemService.transact(BRIDGE_TRANSACTION_CODE, parcelObtain, parcelObtain2, 0);
            parcelObtain2.readException();
            IBinder strongBinder = parcelObtain2.readStrongBinder();
            if (strongBinder != null) {
                return strongBinder;
            }
        } catch (Throwable unused) {
        } finally {
            parcelObtain.recycle();
            parcelObtain2.recycle();
        }
        return null;
    }

    public static boolean isSui() {
        return isSui;
    }

    public static boolean init(String str) {
        IBinder iBinderRequestBinder = requestBinder();
        if (iBinderRequestBinder != null) {
            Shizuku.onBinderReceived(iBinderRequestBinder, str);
            isSui = true;
            return true;
        }
        isSui = false;
        return false;
    }
}
