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
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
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
        if (!fontAccessRegistered) {
            fontAccessRegistered = true;
            // TrueTypeFont.open() calls FontManagerFactory.getInstance(),
            // which would otherwise try the missing X11FontManager.
            System.setProperty("sun.font.fontmanager", "sun.font.FontManager");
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
        final byte[] bytes = readFontResource(fileName);
        if (bytes == null) {
            throw new IllegalArgumentException("font resource not found: " + fileName);
        }
        return new MemTrueTypeFont(fileName, bytes);
    }

    private static byte[] readFontResource(String fileName) {
        InputStream in = null;
        try {
            final Class<?> ttfCls = Class.forName("org.jnode.awt.font.truetype.TTFFont");
            in = ttfCls.getResourceAsStream("/" + fileName);
        } catch (Throwable ignored) {
        }
        if (in == null) {
            try {
                final ClassLoader cl = Thread.currentThread().getContextClassLoader();
                if (cl != null) {
                    in = cl.getResourceAsStream(fileName);
                }
            } catch (Throwable ignored) {
            }
        }
        if (in == null) {
            try {
                in = ClassLoader.getSystemResourceAsStream(fileName);
            } catch (Throwable ignored) {
            }
        }
        if (in == null) {
            return null;
        }
        try {
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            final byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) {
                    bos.write(buf, 0, n);
                }
            }
            in.close();
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

}
