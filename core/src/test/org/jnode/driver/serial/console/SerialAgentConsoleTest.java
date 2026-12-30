/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * version 2.1 of the License, or (at your option) any later version.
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

package org.jnode.driver.serial.console;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.channels.ByteChannel;

import org.jnode.driver.Device;
import org.jnode.driver.character.ChannelAlreadyOwnedException;
import org.jnode.driver.console.ConsoleManager;
import org.jnode.driver.serial.SerialPortAPI;
import org.junit.Test;

public class SerialAgentConsoleTest {

    @Test
    public void testClearEmitsAnsiClearScreenWithoutReconfiguringPort() throws Exception {
        final RecordingSerialPort port = new RecordingSerialPort();
        final SerialAgentConsole console = new SerialAgentConsole(stubConsoleManager(),
                "agent-test", port);
        try {
            console.clear();

            final String expected = "\033[2J\033[H";
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline &&
                    port.getReceived().length() < expected.length()) {
                Thread.sleep(10);
            }
            assertEquals("clear() did not emit the ANSI clear-screen sequence",
                    expected, port.getReceived());
            assertEquals("clear() must not reconfigure (reset) the serial port",
                    0, port.getConfigureCalls());

            console.getOut().write("after-clear");
            deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline &&
                    port.getReceived().indexOf("after-clear") < 0) {
                Thread.sleep(10);
            }
            assertTrue("output after clear() was not delivered: " + port.getReceived(),
                    port.getReceived().indexOf("after-clear") >= 0);
            assertEquals(0, port.getConfigureCalls());
        } finally {
            console.close();
        }
    }

    private static ConsoleManager stubConsoleManager() {
        return (ConsoleManager) Proxy.newProxyInstance(
                SerialAgentConsoleTest.class.getClassLoader(),
                new Class<?>[] {ConsoleManager.class},
                new InvocationHandler() {
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        final Class<?> type = method.getReturnType();
                        if (type == boolean.class) {
                            return Boolean.FALSE;
                        }
                        if (type == int.class) {
                            return Integer.valueOf(0);
                        }
                        if (type == long.class) {
                            return Long.valueOf(0L);
                        }
                        return null;
                    }
                });
    }

    private static final class RecordingSerialPort implements SerialPortAPI {

        private final StringBuilder received = new StringBuilder();
        private int configureCalls;

        public void configure(int divisor, int bits, boolean longStop,
                boolean parity, boolean pEven) {
            configureCalls++;
        }

        public void configure(int divisor) {
            configureCalls++;
        }

        int getConfigureCalls() {
            return configureCalls;
        }

        public boolean isDataAvailable() {
            return false;
        }

        public int readSingle() {
            return -1;
        }

        public void flush() {
        }

        public void writeSingle(int value) {
            synchronized (received) {
                received.append((char) (value & 0xFF));
            }
        }

        String getReceived() {
            synchronized (received) {
                return received.toString();
            }
        }

        public ByteChannel getChannel(Device owner) throws ChannelAlreadyOwnedException {
            return new ByteChannel() {
                public int read(ByteBuffer dst) {
                    return 0;
                }

                public int write(ByteBuffer src) {
                    return src.remaining();
                }

                public boolean isOpen() {
                    return true;
                }

                public void close() {
                }
            };
        }
    }
}
