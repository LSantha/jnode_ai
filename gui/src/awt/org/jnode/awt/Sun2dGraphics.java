/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 59 Temple Place, Suite 330, Boston, MA 02111-1301 USA.
 */

package org.jnode.awt;

import gnu.classpath.SystemProperties;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * SunGraphics2D stack for BufferedImage graphics, gated by
 * the {@code jnode.graphics.sun2d} system property
 * (unset/{@code buffered}/{@code true}/{@code on} = enabled, the
 * default; {@code off}/{@code false}/{@code 0} = disabled, legacy
 * stack). The property is read on every creation, so it
 * can be set at runtime ({@code System.setProperty}) before
 * creating images.
 *
 * <p>Default-on was tried on 2026-12-20 and reverted the same
 * day (per-operation image snapshotting, peculiar Sun2D text);
 * it is enabled by default again now that the Marlin engine is
 * imported and validated in-guest, the snapshot wrapper is gone,
 * monospaced family aliases resolve correctly, and text defaults
 * to grayscale AA. Known remaining issue: the Swing console's
 * drawChars content can duplicate side-by-side under Sun2D
 * (tile-blit translation handling in the Sun2D path). Set the
 * property to {@code off} to fall back to the legacy stack for
 * a boot.
 *
 * <p>Screen/peer graphics are unchanged in both modes (there
 * is no screen SurfaceData for SunGraphics2D yet). The
 * SunGraphics2D delegate is returned directly (no snapshot
 * wrapper): failures while creating it (missing engine,
 * loop construction errors - all seen during bring-up)
 * disable the Sun stack globally for the boot and fall
 * back to the legacy stack for that image.
 *
 * <p>Construction is reflection-only on purpose: direct
 * references to sun.java2d classes made the VM JIT fail
 * compiling the calling method during bring-up probes.
 */
public final class Sun2dGraphics {

    private static boolean failed;
    private static boolean engineReady;

    // Reflection results cached after first successful
    // resolution: createBufferedGraphics runs per
    // BufferedImage.createGraphics() call (e.g. per Swing
    // offscreen tile paint), and re-resolving the
    // constructor/method through Class.forName reflection
    // on every call is measurable overhead.
    private static Method bufCreateData;
    private static Constructor<?> sgCtor;
    private static Font defaultFont;

    private Sun2dGraphics() {
    }

    public static boolean isEnabled() {
        if (failed) {
            return false;
        }
        // Default-on (see class javadoc): only an explicit
        // off/false/0 disables the Sun stack.
        final String v = SystemProperties.getProperty("jnode.graphics.sun2d");
        return v == null || "".equals(v) || (!"off".equalsIgnoreCase(v)
            && !"false".equalsIgnoreCase(v) && !"0".equals(v));
    }

    /**
     * @return a failover-wrapped SunGraphics2D for the image, or null when the
     *         Sun stack is disabled/unavailable (caller falls
     *         back to the current stack)
     */
    public static Graphics2D createBufferedGraphics(BufferedImage image) {
        if (!isEnabled()) {
            return null;
        }
        try {
            ensureEngine();
            preloadLoops();
            if (bufCreateData == null) {
                final Class<?> bufCls = Class.forName("sun.awt.image.BufImgSurfaceData");
                bufCreateData = bufCls.getMethod("createData", BufferedImage.class);
                final Class<?> sgCls = Class.forName("sun.java2d.SunGraphics2D");
                sgCtor = sgCls.getConstructor(
                    Class.forName("sun.java2d.SurfaceData"),
                    Color.class, Color.class, Font.class);
                sgCtor.setAccessible(true);
                defaultFont = new Font("Dialog", Font.PLAIN, 12);
            }
            final Object sd = bufCreateData.invoke(null, image);
            final Graphics2D sun2d = (Graphics2D) sgCtor.newInstance(sd,
                Color.BLACK, Color.WHITE, defaultFont);
            // The default Sun2D text AA mode on JNode produces binary
            // glyph masks; request grayscale coverage instead.
            sun2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            // Route shape rendering through the Marlin AA pipe: the
            // non-AA span renderer damaged rounded window/button
            // contours on JNode. Text AA is set above regardless.
            sun2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
            return sun2d;
        } catch (Throwable t) {
            noteFailure(t);
            return null;
        }
    }

    /**
     * Record the first Sun2D creation failure: disables the
     * Sun stack globally for the rest of the boot and logs
     * the cause once.
     */
    static void noteFailure(Throwable t) {
        if (failed) {
            return;
        }
        failed = true;
        Throwable cause = t;
        while ((cause instanceof InvocationTargetException)
                && (((InvocationTargetException) cause).getTargetException() != null)) {
            cause = ((InvocationTargetException) cause).getTargetException();
        }
        org.jnode.vm.Unsafe.debug("SUN2D disabled after failure: "
            + cause.getClass().getName() + " " + cause.getMessage() + "\n");
        Throwable nested = cause.getCause();
        for (int depth = 0; depth < 4 && nested != null; depth++) {
            org.jnode.vm.Unsafe.debug("SUN2D cause: "
                + nested.getClass().getName() + " " + nested.getMessage() + "\n");
            nested = nested.getCause();
        }
        final StackTraceElement[] st = cause.getStackTrace();
        final int lim = Math.min(st.length, 40);
        for (int i = 0; i < lim; i++) {
            org.jnode.vm.Unsafe.debug("SUN2D at " + st[i].getClassName()
                + "." + st[i].getMethodName()
                + (st[i].getLineNumber() >= 0
                    ? ":" + st[i].getLineNumber() : "") + "\n");
        }
    }

    private static boolean loopsPreloaded;

    // JNode's Class.forName does not run <clinit> here, and the
    // Java loops are otherwise never registered in the boot
    // image (registerNativeLoops is an empty stub), so general
    // op construction fails. Force-init our direct loops
    // (MaskBlit with correct mask/composite handling, direct
    // FillRect/MaskFill on the destination raster) by
    // instantiating one registered primitive of each.
    private static void preloadLoops() throws Exception {
        if (loopsPreloaded) {
            return;
        }
        loopsPreloaded = true;
        final Class<?> stCls = Class.forName("sun.java2d.loops.SurfaceType");
        final Class<?> ctCls = Class.forName("sun.java2d.loops.CompositeType");
        final Object intArgb = stCls.getField("IntArgb").get(null);
        final Object srcNoEa = ctCls.getField("SrcNoEa").get(null);
        final Object any = stCls.getField("Any").get(null);
        final String[] loopClasses = {
            "org.jnode.awt.java2d.loops.JNodeMaskBlit",
            "org.jnode.awt.java2d.loops.JNodeFillRect",
            "org.jnode.awt.java2d.loops.JNodeMaskFill",
            "org.jnode.awt.java2d.loops.JNodeBlit",
            "org.jnode.awt.java2d.loops.JNodeScaledBlit",
            "org.jnode.awt.java2d.loops.JNodeFillSpans",
            "org.jnode.awt.java2d.loops.JNodeBlitBg",
            // Java TransformHelper: upstream's is native-only and
            // unregistered here, so generic transformed drawImage
            // (renderImageXform) found a null helper. Instantiating
            // it runs its static registration block.
            "org.jnode.awt.java2d.loops.JNodeTransformHelper",
        };
        for (int i = 0; i < loopClasses.length; i++) {
            final Class<?> lc = Class.forName(loopClasses[i]);
            final Constructor<?> ctor = lc.getConstructor(stCls, ctCls, stCls);
            ctor.setAccessible(true);
            ctor.newInstance(intArgb, srcNoEa, any);
        }
    }

    // RenderingEngine.getInstance() finds no module in the boot
    // image (ServiceLoader sees no pisces registration);
    // inject a direct PiscesRenderingEngine instance into its
    // private static slot so SunGraphics2D pipes find it.
    private static void ensureEngine() throws Exception {
        if (engineReady) {
            return;
        }
        engineReady = true;
        final Class<?> reCls = Class.forName("sun.java2d.pipe.RenderingEngine");
        try {
            final Method getInstance = reCls.getMethod("getInstance");
            getInstance.invoke(null);
            return;
        } catch (InvocationTargetException ex) {
            // fall through to direct injection
        }
        final Class<?> piscesCls = Class.forName("sun.java2d.pisces.PiscesRenderingEngine");
        final Object engine = piscesCls.newInstance();
        final Field f = reCls.getDeclaredField("reImpl");
        f.setAccessible(true);
        f.set(null, engine);
    }
}
