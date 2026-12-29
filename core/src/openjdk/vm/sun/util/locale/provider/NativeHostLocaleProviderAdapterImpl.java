/*
 * $Id$
 *
 * Copyright (C) 2003-2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package sun.util.locale.provider;

/**
 * Native bridge for {@link HostLocaleProviderAdapterImpl}.  JNode does not
 * use the host locale provider (the locale stack uses the JRE/CLDR providers);
 * the single native method is stubbed with simple POSIX patterns so the class
 * passes the native-method check.
 */
class NativeHostLocaleProviderAdapterImpl {

    private NativeHostLocaleProviderAdapterImpl() {
    }

    private static String getPattern(int dateStyle, int timeStyle, String langtag) {
        if (dateStyle >= 0 && timeStyle >= 0) {
            return "%m/%d/%Y %H:%M:%S";
        }
        if (dateStyle >= 0) {
            return "%m/%d/%Y";
        }
        return "%H:%M:%S";
    }
}
