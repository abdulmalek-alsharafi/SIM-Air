/*
 * Copyright (c) LSPosed (LSPosed/AndroidHiddenApiBypass)
 * Source: https://github.com/LSPosed/AndroidHiddenApiBypass
 * SPDX-License-Identifier: Apache-2.0
 * See LICENSE and NOTICE in the project root for full license text.
 */
package org.lsposed.hiddenapibypass;

import java.lang.invoke.MethodHandleInfo;
import java.lang.invoke.MethodType;
import java.lang.reflect.Member;

@SuppressWarnings({"unused", "FieldCanBeLocal"})
public final class Helper {
    public static class AccessibleObject {
        private boolean override;
    }

    public static final class Class {
        private transient ClassLoader classLoader;
        private transient java.lang.Class<?> componentType;
        private transient Object dexCache;
        private transient Object extData;
        private transient Object[] ifTable;
        private transient String name;
        private transient java.lang.Class<?> superClass;
        private transient Object vtable;
        private transient long iFields;
        private transient long methods;
        private transient long sFields;
        private transient int accessFlags;
        private transient int classFlags;
        private transient int classSize;
        private transient int clinitThreadId;
        private transient int dexClassDefIndex;
        private volatile transient int dexTypeIndex;
        private transient int numReferenceInstanceFields;
        private transient int numReferenceStaticFields;
        private transient int objectSize;
        private transient int objectSizeAllocFastPath;
        private transient int primitiveType;
        private transient int referenceInstanceOffsets;
        private transient int status;
        private transient short copiedMethodsOffset;
        private transient short virtualMethodsOffset;
    }

    public static final class Executable extends AccessibleObject {
        private Class declaringClass;
        private Class declaringClassOfOverriddenMethod;
        private Object[] parameters;
        private long artMethod;
        private int accessFlags;
    }

    public static class MethodHandle {
        private final MethodType type = null;
        private MethodType nominalType;
        private MethodHandle cachedSpreadInvoker;
        protected final int handleKind = 0;
        protected final long artFieldOrMethod = 0;
    }

    public static final class MethodHandleImpl extends MethodHandle {
        private final MethodHandleInfo info = null;
    }

    public static final class HandleInfo {
        private final Member member = null;
        private final MethodHandle handle = null;
    }

    public static class InvokeStub {
        private InvokeStub(Object... args) {
            throw new IllegalStateException("Failed to new an instance");
        }

        private static Object invoke(Object... args) {
            throw new IllegalStateException("Failed to invoke the method");
        }
    }

    public static class NeverCall {
        private static void a() {}
        private static void b() {}
        private static int s;
        private static int t;
        private int i;
        private int j;
    }
}
