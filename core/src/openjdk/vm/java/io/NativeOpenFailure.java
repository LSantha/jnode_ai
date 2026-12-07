/*
 * Copyright (c) 2003-2026, JNode.org
 *
 * This library is free software; you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package java.io;

/**
 * JNode: builds the {@link FileNotFoundException} reported when an open()
 * fails, so the real reason reaches the exception message and not only
 * {@link Throwable#getCause()}.
 * <p>
 * HotSpot reports open failures as {@code FileNotFoundException:
 * <path> (<reason>)}; the JNode {@code Native*} streams used to keep the
 * reason solely in the cause, so callers printing only the message saw the
 * path twice. An underlying {@link FileNotFoundException} is passed through
 * unchanged: its message already names the file, and wrapping it would
 * produce {@code path (path)}.
 */
class NativeOpenFailure {

    private NativeOpenFailure() {
    }

    static FileNotFoundException wrap(String name, IOException cause) {
        if (cause instanceof FileNotFoundException) {
            return (FileNotFoundException) cause;
        }
        final String reason = cause.getMessage();
        final FileNotFoundException fnfe;
        if (reason == null) {
            fnfe = new FileNotFoundException(name);
        } else {
            fnfe = new FileNotFoundException(name + " (" + reason + ")");
        }
        fnfe.initCause(cause);
        return fnfe;
    }
}
