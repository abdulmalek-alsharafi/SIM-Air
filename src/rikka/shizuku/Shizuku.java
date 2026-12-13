/*
 * Copyright (c) 2021 RikkaW (RikkaApps/Shizuku-API)
 * Source: https://github.com/RikkaApps/Shizuku-API
 * SPDX-License-Identifier: MIT
 * See NOTICE in the project root for full license text.
 */
package rikka.shizuku;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import moe.shizuku.server.IShizukuApplication;
import moe.shizuku.server.IShizukuService;

/* loaded from: classes.dex */
public class Shizuku {
    private static IBinder binder = null;
    private static boolean binderReady = false;
    private static boolean permissionGranted = false;
    private static boolean preV11 = false;
    private static int serverApiVersion = -1;
    private static String serverContext = null;
    private static int serverPatchVersion = -1;
    private static int serverUid = -1;
    private static IShizukuService service = null;
    private static boolean shouldShowRequestPermissionRationale = false;
    private static final IShizukuApplication SHIZUKU_APPLICATION = new IShizukuApplication.Stub() { // from class: rikka.shizuku.Shizuku.1
        @Override // moe.shizuku.server.IShizukuApplication
        public void showPermissionConfirmation(int i, int i2, String str, int i3) {
        }

        @Override // moe.shizuku.server.IShizukuApplication
        public void bindApplication(Bundle bundle) {
            int unused = Shizuku.serverUid = bundle.getInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_UID, -1);
            int unused2 = Shizuku.serverApiVersion = bundle.getInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_VERSION, -1);
            int unused3 = Shizuku.serverPatchVersion = bundle.getInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_PATCH_VERSION, -1);
            String unused4 = Shizuku.serverContext = bundle.getString(ShizukuApiConstants.BIND_APPLICATION_SERVER_SECONTEXT);
            boolean unused5 = Shizuku.permissionGranted = bundle.getBoolean(ShizukuApiConstants.BIND_APPLICATION_PERMISSION_GRANTED, false);
            boolean unused6 = Shizuku.shouldShowRequestPermissionRationale = bundle.getBoolean(ShizukuApiConstants.BIND_APPLICATION_SHOULD_SHOW_REQUEST_PERMISSION_RATIONALE, false);
            Shizuku.scheduleBinderReceivedListeners();
        }

        @Override // moe.shizuku.server.IShizukuApplication
        public void dispatchRequestPermissionResult(int i, Bundle bundle) {
            Shizuku.scheduleRequestPermissionResultListener(i, bundle.getBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED, false) ? 0 : -1);
        }
    };
    private static final IBinder.DeathRecipient DEATH_RECIPIENT = new IBinder.DeathRecipient() { // from class: rikka.shizuku.Shizuku.5
        @Override // android.os.IBinder.DeathRecipient
        public final void binderDied() {
            Shizuku.lambda$static$0();
        }
    };
    private static final List<ListenerHolder<OnBinderReceivedListener>> RECEIVED_LISTENERS = new ArrayList();
    private static final List<ListenerHolder<OnBinderDeadListener>> DEAD_LISTENERS = new ArrayList();
    private static final List<ListenerHolder<OnRequestPermissionResultListener>> PERMISSION_LISTENERS = new ArrayList();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    /* compiled from: D8$$SyntheticClass */
    /* renamed from: rikka.shizuku.Shizuku$0, reason: invalid class name */
    public static final /* synthetic */ class AnonymousClass0 implements Runnable {
        public final /* synthetic */ OnBinderReceivedListener f$0;

        public /* synthetic */ AnonymousClass0(OnBinderReceivedListener onBinderReceivedListener) {
            this.f$0 = onBinderReceivedListener;
        }

        @Override // java.lang.Runnable
        public final void run() {
            this.f$0.onBinderReceived();
        }
    }

    public interface OnBinderDeadListener {
        void onBinderDead();
    }

    public interface OnBinderReceivedListener {
        void onBinderReceived();
    }

    public interface OnRequestPermissionResultListener {
        void onRequestPermissionResult(int i, int i2);
    }

    public static int getLatestServiceVersion() {
        return 13;
    }

    static /* synthetic */ void lambda$static$0() {
        binderReady = false;
        onBinderReceived(null, null);
    }

    private static boolean attachApplicationV13(IBinder iBinder, String str) throws RemoteException {
        Bundle bundle = new Bundle();
        bundle.putInt(ShizukuApiConstants.ATTACH_APPLICATION_API_VERSION, 13);
        bundle.putString(ShizukuApiConstants.ATTACH_APPLICATION_PACKAGE_NAME, str);
        Parcel parcelObtain = Parcel.obtain();
        Parcel parcelObtain2 = Parcel.obtain();
        try {
            parcelObtain.writeInterfaceToken(ShizukuApiConstants.BINDER_DESCRIPTOR);
            parcelObtain.writeStrongBinder(SHIZUKU_APPLICATION.asBinder());
            parcelObtain.writeInt(1);
            bundle.writeToParcel(parcelObtain, 0);
            boolean zTransact = iBinder.transact(18, parcelObtain, parcelObtain2, 0);
            parcelObtain2.readException();
            return zTransact;
        } finally {
            parcelObtain2.recycle();
            parcelObtain.recycle();
        }
    }

    private static boolean attachApplicationV11(IBinder iBinder, String str) throws RemoteException {
        Parcel parcelObtain = Parcel.obtain();
        Parcel parcelObtain2 = Parcel.obtain();
        try {
            parcelObtain.writeInterfaceToken(ShizukuApiConstants.BINDER_DESCRIPTOR);
            parcelObtain.writeStrongBinder(SHIZUKU_APPLICATION.asBinder());
            parcelObtain.writeString(str);
            boolean zTransact = iBinder.transact(14, parcelObtain, parcelObtain2, 0);
            parcelObtain2.readException();
            return zTransact;
        } finally {
            parcelObtain2.recycle();
            parcelObtain.recycle();
        }
    }

    public static void onBinderReceived(IBinder iBinder, String str) {
        IBinder iBinder2 = binder;
        if (iBinder2 == iBinder) {
            return;
        }
        if (iBinder == null) {
            binder = null;
            service = null;
            serverUid = -1;
            serverApiVersion = -1;
            serverContext = null;
            scheduleBinderDeadListeners();
            return;
        }
        if (iBinder2 != null) {
            iBinder2.unlinkToDeath(DEATH_RECIPIENT, 0);
        }
        binder = iBinder;
        service = IShizukuService.Stub.asInterface(iBinder);
        try {
            binder.linkToDeath(DEATH_RECIPIENT, 0);
        } catch (Throwable unused) {
            Log.i("ShizukuApplication", "attachApplication");
        }
        try {
            if (!attachApplicationV13(binder, str) && !attachApplicationV11(binder, str)) {
                preV11 = true;
            }
            Log.i("ShizukuApplication", "attachApplication");
        } catch (Throwable th) {
            Log.w("ShizukuApplication", Log.getStackTraceString(th));
        }
        if (preV11) {
            binderReady = true;
            scheduleBinderReceivedListeners();
        }
    }

    private static class ListenerHolder<T> {
        private final Handler handler;
        private final T listener;

        private ListenerHolder(T t, Handler handler) {
            this.listener = t;
            this.handler = handler;
        }

        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj != null && getClass() == obj.getClass()) {
                ListenerHolder listenerHolder = (ListenerHolder) obj;
                if (Objects.equals(this.listener, listenerHolder.listener) && Objects.equals(this.handler, listenerHolder.handler)) {
                    return true;
                }
            }
            return false;
        }

        public int hashCode() {
            return Objects.hash(this.listener, this.handler);
        }
    }

    public static void addBinderReceivedListener(OnBinderReceivedListener onBinderReceivedListener) {
        addBinderReceivedListener(onBinderReceivedListener, null);
    }

    public static void addBinderReceivedListener(OnBinderReceivedListener onBinderReceivedListener, Handler handler) {
        addBinderReceivedListener((OnBinderReceivedListener) Objects.requireNonNull(onBinderReceivedListener), false, handler);
    }

    public static void addBinderReceivedListenerSticky(OnBinderReceivedListener onBinderReceivedListener) {
        addBinderReceivedListenerSticky((OnBinderReceivedListener) Objects.requireNonNull(onBinderReceivedListener), null);
    }

    public static void addBinderReceivedListenerSticky(OnBinderReceivedListener onBinderReceivedListener, Handler handler) {
        addBinderReceivedListener((OnBinderReceivedListener) Objects.requireNonNull(onBinderReceivedListener), true, handler);
    }

    private static void addBinderReceivedListener(OnBinderReceivedListener onBinderReceivedListener, boolean z, Handler handler) {
        if (z && binderReady) {
            if (handler != null) {
                Objects.requireNonNull(onBinderReceivedListener);
                handler.post(new AnonymousClass0(onBinderReceivedListener));
            } else if (Looper.myLooper() == Looper.getMainLooper()) {
                onBinderReceivedListener.onBinderReceived();
            } else {
                Handler handler2 = MAIN_HANDLER;
                Objects.requireNonNull(onBinderReceivedListener);
                handler2.post(new AnonymousClass0(onBinderReceivedListener));
            }
        }
        List<ListenerHolder<OnBinderReceivedListener>> list = RECEIVED_LISTENERS;
        synchronized (list) {
            list.add(new ListenerHolder<>(onBinderReceivedListener, handler));
        }
    }

    public static boolean removeBinderReceivedListener(final OnBinderReceivedListener onBinderReceivedListener) {
        boolean zRemoveIf;
        List<ListenerHolder<OnBinderReceivedListener>> list = RECEIVED_LISTENERS;
        synchronized (list) {
            zRemoveIf = list.removeIf(new Predicate() { // from class: rikka.shizuku.Shizuku.8
                @Override // java.util.function.Predicate
                public final boolean test(Object obj) {
                    return Shizuku.lambda$removeBinderReceivedListener$1(onBinderReceivedListener, (ListenerHolder) obj);
                }
            });
        }
        return zRemoveIf;
    }

    static /* synthetic */ boolean lambda$removeBinderReceivedListener$1(OnBinderReceivedListener onBinderReceivedListener, ListenerHolder listenerHolder) {
        return listenerHolder.listener == onBinderReceivedListener;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void scheduleBinderReceivedListeners() {
        List<ListenerHolder<OnBinderReceivedListener>> list = RECEIVED_LISTENERS;
        synchronized (list) {
            for (ListenerHolder<OnBinderReceivedListener> listenerHolder : list) {
                if (((ListenerHolder) listenerHolder).handler != null) {
                    Handler handler = ((ListenerHolder) listenerHolder).handler;
                    OnBinderReceivedListener onBinderReceivedListener = (OnBinderReceivedListener) ((ListenerHolder) listenerHolder).listener;
                    Objects.requireNonNull(onBinderReceivedListener);
                    handler.post(new AnonymousClass0(onBinderReceivedListener));
                } else if (Looper.myLooper() == Looper.getMainLooper()) {
                    ((OnBinderReceivedListener) ((ListenerHolder) listenerHolder).listener).onBinderReceived();
                } else {
                    Handler handler2 = MAIN_HANDLER;
                    OnBinderReceivedListener onBinderReceivedListener2 = (OnBinderReceivedListener) ((ListenerHolder) listenerHolder).listener;
                    Objects.requireNonNull(onBinderReceivedListener2);
                    handler2.post(new AnonymousClass0(onBinderReceivedListener2));
                }
            }
        }
        binderReady = true;
    }

    public static void addBinderDeadListener(OnBinderDeadListener onBinderDeadListener) {
        addBinderDeadListener(onBinderDeadListener, null);
    }

    public static void addBinderDeadListener(OnBinderDeadListener onBinderDeadListener, Handler handler) {
        synchronized (RECEIVED_LISTENERS) {
            DEAD_LISTENERS.add(new ListenerHolder<>(onBinderDeadListener, handler));
        }
    }

    public static boolean removeBinderDeadListener(final OnBinderDeadListener onBinderDeadListener) {
        boolean zRemoveIf;
        synchronized (RECEIVED_LISTENERS) {
            zRemoveIf = DEAD_LISTENERS.removeIf(new Predicate() { // from class: rikka.shizuku.Shizuku.4
                @Override // java.util.function.Predicate
                public final boolean test(Object obj) {
                    return Shizuku.lambda$removeBinderDeadListener$2(onBinderDeadListener, (ListenerHolder) obj);
                }
            });
        }
        return zRemoveIf;
    }

    static /* synthetic */ boolean lambda$removeBinderDeadListener$2(OnBinderDeadListener onBinderDeadListener, ListenerHolder listenerHolder) {
        return listenerHolder.listener == onBinderDeadListener;
    }

    private static void scheduleBinderDeadListeners() {
        synchronized (RECEIVED_LISTENERS) {
            for (ListenerHolder<OnBinderDeadListener> listenerHolder : DEAD_LISTENERS) {
                if (((ListenerHolder) listenerHolder).handler != null) {
                    Handler handler = ((ListenerHolder) listenerHolder).handler;
                    final OnBinderDeadListener onBinderDeadListener = (OnBinderDeadListener) ((ListenerHolder) listenerHolder).listener;
                    Objects.requireNonNull(onBinderDeadListener);
                    handler.post(new Runnable() { // from class: rikka.shizuku.Shizuku.6
                        @Override // java.lang.Runnable
                        public final void run() {
                            onBinderDeadListener.onBinderDead();
                        }
                    });
                } else if (Looper.myLooper() == Looper.getMainLooper()) {
                    ((OnBinderDeadListener) ((ListenerHolder) listenerHolder).listener).onBinderDead();
                } else {
                    Handler handler2 = MAIN_HANDLER;
                    final OnBinderDeadListener onBinderDeadListener2 = (OnBinderDeadListener) ((ListenerHolder) listenerHolder).listener;
                    Objects.requireNonNull(onBinderDeadListener2);
                    handler2.post(new Runnable() { // from class: rikka.shizuku.Shizuku.6
                        @Override // java.lang.Runnable
                        public final void run() {
                            onBinderDeadListener2.onBinderDead();
                        }
                    });
                }
            }
        }
    }

    public static void addRequestPermissionResultListener(OnRequestPermissionResultListener onRequestPermissionResultListener) {
        addRequestPermissionResultListener(onRequestPermissionResultListener, null);
    }

    public static void addRequestPermissionResultListener(OnRequestPermissionResultListener onRequestPermissionResultListener, Handler handler) {
        synchronized (RECEIVED_LISTENERS) {
            PERMISSION_LISTENERS.add(new ListenerHolder<>(onRequestPermissionResultListener, handler));
        }
    }

    public static boolean removeRequestPermissionResultListener(final OnRequestPermissionResultListener onRequestPermissionResultListener) {
        boolean zRemoveIf;
        synchronized (RECEIVED_LISTENERS) {
            zRemoveIf = PERMISSION_LISTENERS.removeIf(new Predicate() { // from class: rikka.shizuku.Shizuku.7
                @Override // java.util.function.Predicate
                public final boolean test(Object obj) {
                    return Shizuku.lambda$removeRequestPermissionResultListener$3(onRequestPermissionResultListener, (ListenerHolder) obj);
                }
            });
        }
        return zRemoveIf;
    }

    static /* synthetic */ boolean lambda$removeRequestPermissionResultListener$3(OnRequestPermissionResultListener onRequestPermissionResultListener, ListenerHolder listenerHolder) {
        return listenerHolder.listener == onRequestPermissionResultListener;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void scheduleRequestPermissionResultListener(final int i, final int i2) {
        synchronized (RECEIVED_LISTENERS) {
            for (final ListenerHolder<OnRequestPermissionResultListener> listenerHolder : PERMISSION_LISTENERS) {
                if (((ListenerHolder) listenerHolder).handler != null) {
                    ((ListenerHolder) listenerHolder).handler.post(new Runnable() { // from class: rikka.shizuku.Shizuku.2
                        @Override // java.lang.Runnable
                        public final void run() {
                            Shizuku.lambda$scheduleRequestPermissionResultListener$4(listenerHolder, i, i2);
                        }
                    });
                } else if (Looper.myLooper() == Looper.getMainLooper()) {
                    ((OnRequestPermissionResultListener) ((ListenerHolder) listenerHolder).listener).onRequestPermissionResult(i, i2);
                } else {
                    MAIN_HANDLER.post(new Runnable() { // from class: rikka.shizuku.Shizuku.3
                        @Override // java.lang.Runnable
                        public final void run() {
                            Shizuku.lambda$scheduleRequestPermissionResultListener$5(listenerHolder, i, i2);
                        }
                    });
                }
            }
        }
    }

    static /* synthetic */ void lambda$scheduleRequestPermissionResultListener$4(ListenerHolder listenerHolder, int i, int i2) {
        ((OnRequestPermissionResultListener) listenerHolder.listener).onRequestPermissionResult(i, i2);
    }

    static /* synthetic */ void lambda$scheduleRequestPermissionResultListener$5(ListenerHolder listenerHolder, int i, int i2) {
        ((OnRequestPermissionResultListener) listenerHolder.listener).onRequestPermissionResult(i, i2);
    }

    protected static IShizukuService requireService() {
        IShizukuService iShizukuService = service;
        if (iShizukuService != null) {
            return iShizukuService;
        }
        throw new IllegalStateException("binder haven't been received");
    }

    public static IBinder getBinder() {
        return binder;
    }

    public static boolean pingBinder() {
        IBinder iBinder = binder;
        return iBinder != null && iBinder.pingBinder();
    }

    private static RuntimeException rethrowAsRuntimeException(RemoteException remoteException) {
        return new RuntimeException(remoteException);
    }

    public static void transactRemote(Parcel parcel, Parcel parcel2, int i) throws RemoteException {
        try {
            requireService().asBinder().transact(1, parcel, parcel2, i);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    private static ShizukuRemoteProcess newProcess(String[] strArr, String[] strArr2, String str) {
        try {
            return new ShizukuRemoteProcess(requireService().newProcess(strArr, strArr2, str));
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static int getUid() {
        int i = serverUid;
        if (i != -1) {
            return i;
        }
        try {
            int uid = requireService().getUid();
            serverUid = uid;
            return uid;
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        } catch (SecurityException unused) {
            return -1;
        }
    }

    public static int getVersion() {
        int i = serverApiVersion;
        if (i != -1) {
            return i;
        }
        try {
            int version = requireService().getVersion();
            serverApiVersion = version;
            return version;
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        } catch (SecurityException unused) {
            return -1;
        }
    }

    public static boolean isPreV11() {
        return preV11;
    }

    public static String getSELinuxContext() {
        String str = serverContext;
        if (str != null) {
            return str;
        }
        try {
            String sELinuxContext = requireService().getSELinuxContext();
            serverContext = sELinuxContext;
            return sELinuxContext;
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        } catch (SecurityException unused) {
            return null;
        }
    }

    public static class UserServiceArgs {
        final ComponentName componentName;
        String processName;
        String tag;
        int versionCode = 1;
        boolean debuggable = false;
        boolean daemon = true;
        boolean use32BitAppProcess = false;

        public UserServiceArgs(ComponentName componentName) {
            this.componentName = componentName;
        }

        public UserServiceArgs daemon(boolean z) {
            this.daemon = z;
            return this;
        }

        public UserServiceArgs tag(String str) {
            this.tag = str;
            return this;
        }

        public UserServiceArgs version(int i) {
            this.versionCode = i;
            return this;
        }

        public UserServiceArgs debuggable(boolean z) {
            this.debuggable = z;
            return this;
        }

        public UserServiceArgs processNameSuffix(String str) {
            this.processName = str;
            return this;
        }

        private UserServiceArgs use32BitAppProcess(boolean z) {
            this.use32BitAppProcess = z;
            return this;
        }

        /* JADX INFO: Access modifiers changed from: private */
        public Bundle forAdd() {
            Bundle bundle = new Bundle();
            bundle.putParcelable(ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT, this.componentName);
            bundle.putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_DEBUGGABLE, this.debuggable);
            bundle.putInt(ShizukuApiConstants.USER_SERVICE_ARG_VERSION_CODE, this.versionCode);
            bundle.putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_DAEMON, this.daemon);
            bundle.putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_USE_32_BIT_APP_PROCESS, this.use32BitAppProcess);
            bundle.putString(ShizukuApiConstants.USER_SERVICE_ARG_PROCESS_NAME, (String) Objects.requireNonNull(this.processName, "process name suffix must not be null"));
            String str = this.tag;
            if (str != null) {
                bundle.putString(ShizukuApiConstants.USER_SERVICE_ARG_TAG, str);
            }
            return bundle;
        }

        /* JADX INFO: Access modifiers changed from: private */
        public Bundle forRemove(boolean z) {
            Bundle bundle = new Bundle();
            bundle.putParcelable(ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT, this.componentName);
            String str = this.tag;
            if (str != null) {
                bundle.putString(ShizukuApiConstants.USER_SERVICE_ARG_TAG, str);
            }
            bundle.putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_REMOVE, z);
            return bundle;
        }
    }

    public static void bindUserService(UserServiceArgs userServiceArgs, ServiceConnection serviceConnection) {
        ShizukuServiceConnection shizukuServiceConnection = ShizukuServiceConnections.get(userServiceArgs);
        shizukuServiceConnection.addConnection(serviceConnection);
        try {
            requireService().addUserService(shizukuServiceConnection, userServiceArgs.forAdd());
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static int peekUserService(UserServiceArgs userServiceArgs, ServiceConnection serviceConnection) {
        ShizukuServiceConnection shizukuServiceConnection = ShizukuServiceConnections.get(userServiceArgs);
        shizukuServiceConnection.addConnection(serviceConnection);
        try {
            Bundle bundleForAdd = userServiceArgs.forAdd();
            bundleForAdd.putBoolean(ShizukuApiConstants.USER_SERVICE_ARG_NO_CREATE, true);
            int iAddUserService = requireService().addUserService(shizukuServiceConnection, bundleForAdd);
            return (isPreV11() || getVersion() < 13) ? iAddUserService == 0 ? 0 : -1 : iAddUserService;
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static void unbindUserService(UserServiceArgs userServiceArgs, ServiceConnection serviceConnection, boolean z) {
        if (z) {
            try {
                requireService().removeUserService(null, userServiceArgs.forRemove(true));
                return;
            } catch (RemoteException e) {
                throw rethrowAsRuntimeException(e);
            }
        }
        ShizukuServiceConnection shizukuServiceConnection = ShizukuServiceConnections.get(userServiceArgs);
        if (getVersion() >= 14 || (getVersion() == 13 && getServerPatchVersion() >= 4)) {
            try {
                requireService().removeUserService(shizukuServiceConnection, userServiceArgs.forRemove(false));
            } catch (RemoteException e2) {
                throw rethrowAsRuntimeException(e2);
            }
        }
        shizukuServiceConnection.clearConnections();
        ShizukuServiceConnections.remove(shizukuServiceConnection);
    }

    public static int checkRemotePermission(String str) {
        if (serverUid == 0) {
            return 0;
        }
        try {
            return requireService().checkPermission(str);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static void requestPermission(int i) {
        try {
            requireService().requestPermission(i);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static int checkSelfPermission() {
        if (permissionGranted) {
            return 0;
        }
        try {
            boolean zCheckSelfPermission = requireService().checkSelfPermission();
            permissionGranted = zCheckSelfPermission;
            return zCheckSelfPermission ? 0 : -1;
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static boolean shouldShowRequestPermissionRationale() {
        if (permissionGranted) {
            return false;
        }
        if (shouldShowRequestPermissionRationale) {
            return true;
        }
        try {
            boolean zShouldShowRequestPermissionRationale = requireService().shouldShowRequestPermissionRationale();
            shouldShowRequestPermissionRationale = zShouldShowRequestPermissionRationale;
            return zShouldShowRequestPermissionRationale;
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static void exit() {
        try {
            requireService().exit();
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static void attachUserService(IBinder iBinder, Bundle bundle) {
        try {
            requireService().attachUserService(iBinder, bundle);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static void dispatchPermissionConfirmationResult(int i, int i2, int i3, Bundle bundle) {
        try {
            requireService().dispatchPermissionConfirmationResult(i, i2, i3, bundle);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static int getFlagsForUid(int i, int i2) {
        try {
            return requireService().getFlagsForUid(i, i2);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static void updateFlagsForUid(int i, int i2, int i3) {
        try {
            requireService().updateFlagsForUid(i, i2, i3);
        } catch (RemoteException e) {
            throw rethrowAsRuntimeException(e);
        }
    }

    public static int getServerPatchVersion() {
        return serverPatchVersion;
    }
}
