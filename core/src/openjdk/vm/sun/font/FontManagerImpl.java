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

package sun.font;

import java.awt.Font;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * JNode implementation of the FontManager.getFont2D native
 * (see NativeFontManager): resolves a java.awt.Font to a
 * real MemTrueTypeFont backed by one of the TTF files
 * shipped in jnode-fonts.jar, replacing the previous dummy
 * Font2D stub whose strike returned null glyph images (the
 * actual reason SunGraphics2D text failed before reaching
 * the freetype scaler contract).
 *
 * Font files live only as jar resources and TrueTypeFont's
 * FileChannel-based reading is unusable in this VM (JIT
 * compilation of RandomAccessFile.getChannel fails), so the
 * resource bytes are loaded into memory once and served by
 * MemTrueTypeFont. Logical families map to
 * the shipped faces (DejaVu Sans/Mono, Times); italic on
 * faces without an oblique file falls back to algorithmic
 * shear in FreetypeScalerImpl.
 */
final class FontManagerImpl {

    private static final Map<String, MemTrueTypeFont> FONT_BY_FILE =
        new HashMap<String, MemTrueTypeFont>();
    private static final Map<Font, Boolean> CREATED_FONTS =
        Collections.synchronizedMap(new WeakHashMap<Font, Boolean>());

    static boolean isCreatedFont(Font f) {
        return f != null && CREATED_FONTS.containsKey(f);
    }

    static void setCreatedFont(Font f) {
        if (f != null) {
            CREATED_FONTS.put(f, Boolean.TRUE);
        }
    }

    private static boolean shippedFontsRegistered;

    // Register the shipped TTF faces with the classlib
    // FontManager under their real family names, so upstream
    // findFont2D/FDM resolution finds them without any
    // classlib-side fallback heuristics. The public
    // registerFont path is unusable in-guest (its
    // doPrivileged helper fails JIT compilation), so the
    // registries are populated directly (see
    // registerIntoTables). Idempotent; failures are swallowed
    // (the legacy per-request MemTrueTypeFont.load path in
    // getFont2DInternal still serves).
    // Logical families hold real CompositeFonts (single slot
    // each, component resolved from initialisedFonts on first
    // use - see registerIntoTables), matching upstream
    // semantics: getDefaultLogicalFont casts to CompositeFont.
    private static Font2D compositeFor(String fullName, Font2D phys,
                                       String fileKey) {
        return new CompositeFont(fullName,
            new String[] { fileKey },
            new String[] { phys.getFontName(null) },
            1, null, null, true, SunFontManager.getInstance());
    }

    private static void wireLogical(String name, Font2D plain, Font2D bold,
                                    String plainKey, String boldKey) {
        FontFamily fam = FontFamily.getFamily(name);
        if (fam == null) {
            fam = new FontFamily(name, true, Font2D.DEFAULT_RANK);
        }
        if (plain != null) {
            fam.setFont(compositeFor(name + ".plain", plain, plainKey),
                Font.PLAIN);
        }
        if (bold != null) {
            fam.setFont(compositeFor(name + ".bold", bold, boldKey),
                Font.BOLD);
        }
    }

    // Populate FontManager's private registries (the same tables
    // registerFont/addToFontList maintain) via reflection: the
    // public registerFont path is unusable in-guest (its
    // doPrivileged helper fails JIT compilation), and
    // registerFontFile's TrueTypeFont file reads fail likewise.
    private static void registerIntoTables(
            java.util.Map<String, Font2D> byFile) {
        try {
            Class<?> fm = Class.forName("sun.font.FontManager");
            java.lang.reflect.Field fFam =
                fm.getDeclaredField("createdByFamilyName");
            fFam.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Hashtable<String, FontFamily> famTab =
                (java.util.Hashtable<String, FontFamily>) fFam.get(null);
            if (famTab == null) {
                famTab = new java.util.Hashtable<String, FontFamily>();
                fFam.set(null, famTab);
            }
            java.lang.reflect.Field fFull =
                fm.getDeclaredField("createdByFullName");
            fFull.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Hashtable<String, Font2D> fullTab =
                (java.util.Hashtable<String, Font2D>) fFull.get(null);
            if (fullTab == null) {
                fullTab = new java.util.Hashtable<String, Font2D>();
                fFull.set(null, fullTab);
            }
            java.lang.reflect.Field fPhys =
                fm.getDeclaredField("physicalFonts");
            fPhys.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Map<String, PhysicalFont> phys =
                (java.util.Map<String, PhysicalFont>) fPhys.get(null);
            java.lang.reflect.Field fFull2 =
                fm.getDeclaredField("fullNameToFont");
            fFull2.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Map<String, Font2D> full2 =
                (java.util.Map<String, Font2D>) fFull2.get(null);
            java.lang.reflect.Field fInit =
                fm.getDeclaredField("initialisedFonts");
            fInit.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Map<String, Font2DHandle> initFonts =
                (java.util.Map<String, Font2DHandle>) fInit.get(null);
            for (java.util.Map.Entry<String, Font2D> e : byFile.entrySet()) {
                Font2D f2d = e.getValue();
                if (initFonts != null) {
                    // Deferred composite slots resolve through
                    // initialisedFonts first (no file reads).
                    initFonts.put("/jnode/fonts/" + e.getKey(), f2d.handle);
                }
                String famName = f2d.getFamilyName(null);
                FontFamily fam = FontFamily.getFamily(famName);
                if (fam != null) {
                    famTab.put(famName.toLowerCase(java.util.Locale.ENGLISH), fam);
                }
                String full = f2d.getFontName(null);
                String fullLower = full.toLowerCase(java.util.Locale.ENGLISH);
                fullTab.put(fullLower, f2d);
                if (full2 != null) {
                    full2.put(fullLower, f2d);
                }
                if (phys != null && f2d instanceof PhysicalFont) {
                    phys.put(full, (PhysicalFont) f2d);
                }
            }
            java.lang.reflect.Field fReg =
                fm.getDeclaredField("fontsAreRegistered");
            fReg.setAccessible(true);
            fReg.setBoolean(null, true);
            java.lang.reflect.Field fCache =
                fm.getDeclaredField("fontNameCache");
            fCache.setAccessible(true);
            Object cache = fCache.get(null);
            if (cache instanceof java.util.Map) {
                ((java.util.Map<?, ?>) cache).clear();
            }
        } catch (Throwable t) {
            // Best-effort: registries stay unpopulated for the
            // failed entries; per-request loading still serves.
        }
    }

    public static synchronized void registerShippedFonts() {
        if (shippedFontsRegistered) {
            return;
        }
        boolean anyRegistered = false;
        final String[] files = {
            "DejaVuSans.ttf", "DejaVuSans-Bold.ttf",
            "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
            "times.ttf"
        };
        final java.util.Map<String, Font2D> byFile =
            new java.util.HashMap<String, Font2D>();
        for (String file : files) {
            try {
                MemTrueTypeFont tt = createTrueTypeFont(file);
                if (tt == null) {
                    continue;
                }
                byFile.put(file, tt);
                String famName = tt.getFamilyName(null);
                FontFamily fam = FontFamily.getFamily(famName);
                if (fam == null) {
                    fam = new FontFamily(famName, false, Font2D.DEFAULT_RANK);
                }
                fam.setFont(tt, tt.style);
                anyRegistered = true;
            } catch (Throwable t) {
            }
        }
        if (anyRegistered) {
            registerIntoTables(byFile);
            wireLogical("sansserif", byFile.get("DejaVuSans.ttf"),
                byFile.get("DejaVuSans-Bold.ttf"),
                "/jnode/fonts/DejaVuSans.ttf",
                "/jnode/fonts/DejaVuSans-Bold.ttf");
            wireLogical("dialog", byFile.get("DejaVuSans.ttf"),
                byFile.get("DejaVuSans-Bold.ttf"),
                "/jnode/fonts/DejaVuSans.ttf",
                "/jnode/fonts/DejaVuSans-Bold.ttf");
            wireLogical("serif", byFile.get("times.ttf"), null,
                "/jnode/fonts/times.ttf", null);
            wireLogical("monospaced", byFile.get("DejaVuSansMono.ttf"),
                byFile.get("DejaVuSansMono-Bold.ttf"),
                "/jnode/fonts/DejaVuSansMono.ttf",
                "/jnode/fonts/DejaVuSansMono-Bold.ttf");
            wireLogical("dialoginput", byFile.get("DejaVuSansMono.ttf"),
                byFile.get("DejaVuSansMono-Bold.ttf"),
                "/jnode/fonts/DejaVuSansMono.ttf",
                "/jnode/fonts/DejaVuSansMono-Bold.ttf");
        }
        shippedFontsRegistered = anyRegistered;
    }
    private static boolean fontAccessRegistered;

    private FontManagerImpl() {
    }

    private static final class JNodeFontAccess extends FontAccess {
        @Override
        public Font2D getFont2D(Font f) {
            return FontManagerImpl.getFont2DInternal(f);
        }

        @Override
        public void setFont2D(Font f, Font2DHandle h) {
            try {
                final Field fld = Font.class.getDeclaredField("font2DHandle");
                fld.setAccessible(true);
                fld.set(f, h);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void setCreatedFont(Font f) {
            CREATED_FONTS.put(f, Boolean.TRUE);
        }

        @Override
        public boolean isCreatedFont(Font f) {
            return CREATED_FONTS.containsKey(f);
        }
    }

    private static synchronized void ensureFontAccessRegistered() {
        registerShippedFonts();
        if (!fontAccessRegistered) {
            fontAccessRegistered = true;
            // FontManagerFactory resolves via the classlib's own
            // @vm-specific default (sun.font.FontManager); setting the
            // sun.font.fontmanager property here would leak onto the
            // host JDK's bootstrap FontManagerFactory in host-run tests.
            try {
                if (FontAccess.getFontAccess() == null) {
                    FontAccess.setFontAccess(new JNodeFontAccess());
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static Font2D getFont2D(Font font) {
        ensureFontAccessRegistered();
        return getFont2DInternal(font);
    }

    private static Font2D getFont2DInternal(Font font) {
        if (font == null) {
            return null;
        }
        try {
            final String file = fileFor(font);
            synchronized (FontManagerImpl.class) {
                MemTrueTypeFont tt = FONT_BY_FILE.get(file);
                if (tt == null) {
                    tt = createTrueTypeFont(file);
                    FONT_BY_FILE.put(file, tt);
                }
                return tt;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static String fileFor(Font font) {
        final String family = font.getFamily();
        final String fam = (family == null) ? "" : family.toLowerCase();
        final boolean bold = (font.getStyle() & Font.BOLD) != 0;
        if (fam.indexOf("mono") >= 0 || fam.indexOf("fixed") >= 0
                || fam.indexOf("courier") >= 0 || fam.indexOf("dialoginput") >= 0) {
            return bold ? "DejaVuSansMono-Bold.ttf" : "DejaVuSansMono.ttf";
        }
        if (fam.indexOf("sans") >= 0) {
            // Must precede serif: "sansserif" contains "serif".
            return bold ? "DejaVuSans-Bold.ttf" : "DejaVuSans.ttf";
        }
        if (fam.indexOf("serif") >= 0 || fam.indexOf("times") >= 0
                || fam.indexOf("roman") >= 0) {
            return "times.ttf";
        }
        // dialog, sansserif, symbol, zapfdingbats and anything
        // unknown: DejaVu Sans (covers the widest repertoire).
        return bold ? "DejaVuSans-Bold.ttf" : "DejaVuSans.ttf";
    }

    private static MemTrueTypeFont createTrueTypeFont(String fileName)
            throws Exception {
        // MemTrueTypeFont now lives in the classlib (sun.font);
        // resource loading is its load() factory.
        final MemTrueTypeFont tt = MemTrueTypeFont.load(fileName);
        if (tt == null) {
            throw new IllegalArgumentException("font resource not found: " + fileName);
        }
        return tt;
    }

}
