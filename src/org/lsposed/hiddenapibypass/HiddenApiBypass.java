/*
 * Copyright (c) LSPosed (LSPosed/AndroidHiddenApiBypass)
 * Source: https://github.com/LSPosed/AndroidHiddenApiBypass
 * SPDX-License-Identifier: Apache-2.0
 * See LICENSE and NOTICE in the project root for full license text.
 */
package org.lsposed.hiddenapibypass;

import android.util.Log;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import sun.misc.Unsafe;

public final class HiddenApiBypass {
    private static final String TAG = "HiddenApiBypass";
    private static final Unsafe unsafe;
    private static final long methodOffset;
    private static final long artOffset;
    private static final long methodsOffset;
    private static final long artMethodSize;
    private static final long artMethodBias;
    private static final Set<String> signaturePrefixes = new HashSet<>();

    static {
        try {
            Method getUnsafe = Unsafe.class.getDeclaredMethod("getUnsafe");
            unsafe = (Unsafe) getUnsafe.invoke(null);
            methodOffset = unsafe.objectFieldOffset(Helper.Executable.class.getDeclaredField("artMethod"));
            artOffset = unsafe.objectFieldOffset(Helper.MethodHandle.class.getDeclaredField("artFieldOrMethod"));
            methodsOffset = unsafe.objectFieldOffset(Helper.Class.class.getDeclaredField("methods"));

            Method mA = Helper.NeverCall.class.getDeclaredMethod("a");
            Method mB = Helper.NeverCall.class.getDeclaredMethod("b");
            mA.setAccessible(true);
            mB.setAccessible(true);
            MethodHandle mhA = MethodHandles.lookup().unreflect(mA);
            MethodHandle mhB = MethodHandles.lookup().unreflect(mB);
            long aAddr = unsafe.getLong(mhA, artOffset);
            long bAddr = unsafe.getLong(mhB, artOffset);
            long aMethods = unsafe.getLong(Helper.NeverCall.class, methodsOffset);
            artMethodSize = bAddr - aAddr;
            artMethodBias = aAddr - aMethods - artMethodSize;
        } catch (ReflectiveOperationException e) {
            Log.e(TAG, "Initialize error", e);
            throw new ExceptionInInitializerError(e);
        }
    }

    private HiddenApiBypass() {}

    private static boolean checkArgsForInvokeMethod(Class<?>[] params, Object[] args) {
        if (params.length != args.length) return false;
        for (int i = 0; i < params.length; ++i) {
            if (params[i].isPrimitive()) {
                if (params[i] == int.class && !(args[i] instanceof Integer)) return false;
                else if (params[i] == byte.class && !(args[i] instanceof Byte)) return false;
                else if (params[i] == char.class && !(args[i] instanceof Character)) return false;
                else if (params[i] == boolean.class && !(args[i] instanceof Boolean)) return false;
                else if (params[i] == double.class && !(args[i] instanceof Double)) return false;
                else if (params[i] == float.class && !(args[i] instanceof Float)) return false;
                else if (params[i] == long.class && !(args[i] instanceof Long)) return false;
                else if (params[i] == short.class && !(args[i] instanceof Short)) return false;
            } else if (args[i] != null && !params[i].isInstance(args[i])) {
                return false;
            }
        }
        return true;
    }

    public static Object invoke(Class<?> clazz, Object thiz, String methodName, Object... args)
            throws ReflectiveOperationException {
        if (thiz != null && !clazz.isInstance(thiz)) {
            throw new IllegalArgumentException("this object is not an instance of the given class");
        }
        Method stub = Helper.InvokeStub.class.getDeclaredMethod("invoke", Object[].class);
        stub.setAccessible(true);
        long methods = unsafe.getLong(clazz, methodsOffset);
        if (methods == 0) {
            throw new NoSuchMethodException("Cannot find matching method");
        }
        int numMethods = unsafe.getInt(methods);
        for (int i = 0; i < numMethods; i++) {
            long method = methods + i * artMethodSize + artMethodBias;
            unsafe.putLong(stub, methodOffset, method);
            if (methodName.equals(stub.getName())) {
                Class<?>[] params = stub.getParameterTypes();
                if (checkArgsForInvokeMethod(params, args)) {
                    return stub.invoke(thiz, args);
                }
            }
        }
        throw new NoSuchMethodException("Cannot find matching method: " + methodName);
    }

    public static boolean setHiddenApiExemptions(String... prefixes) {
        try {
            Class<?> vmRuntimeClass = Class.forName("dalvik.system.VMRuntime");
            Object runtime = invoke(vmRuntimeClass, null, "getRuntime");
            invoke(vmRuntimeClass, runtime, "setHiddenApiExemptions", (Object) prefixes);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "setHiddenApiExemptions", e);
            return false;
        }
    }

    public static boolean addHiddenApiExemptions(String... prefixes) {
        signaturePrefixes.addAll(Arrays.asList(prefixes));
        String[] arr = signaturePrefixes.toArray(new String[0]);
        return setHiddenApiExemptions(arr);
    }
}
