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
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.fs.iso9660;

import java.io.IOException;
import java.nio.ByteBuffer;

import org.jnode.bootlog.BootLog;
import org.jnode.bootlog.BootLogInstance;
import org.jnode.driver.block.FSBlockDeviceAPI;
import org.jnode.partitions.PartitionTableEntry;
import org.jnode.test.support.ContextManager;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

/**
 * Tests for the bounded volume-descriptor scan in {@link ISO9660Volume}.
 */
public class ISO9660VolumeBoundTest {

    private static final int SECTOR_SIZE = 2048;

    @Before
    public void setUp() throws Exception {
        ContextManager.getInstance().init();
        try {
            BootLogInstance.set(new NoOpBootLog());
        } catch (javax.naming.NameAlreadyBoundException ex) {
            // already bound by an earlier test class in this JVM
        }
    }

    @Test
    public void testValidDescriptorsConstructVolume() throws Exception {
        final FakeDevice dev = new FakeDevice(16, false);
        final ISO9660Volume volume = new ISO9660Volume(dev);
        assertNotNull(volume.getPrimaryVolumeDescriptor());
    }

    @Test
    public void testMissingTerminatorFailsWithinBound() throws Exception {
        final FakeDevice dev = new FakeDevice(16, true);
        try {
            new ISO9660Volume(dev);
            fail("expected IOException when no terminator descriptor is present");
        } catch (IOException expected) {
            assertEquals("Volume descriptor terminator not found within 256 descriptors",
                expected.getMessage());
        }
        assertEquals("scan must stop after the descriptor bound, not read the whole disc",
            256, dev.getReadCount());
    }

    @Test
    public void testInvalidIdentifierFailsImmediately() throws Exception {
        final FakeDevice dev = new FakeDevice(16, false);
        dev.setIdentifier("XXXXX");
        try {
            new ISO9660Volume(dev);
            fail("expected IOException for an invalid descriptor identifier");
        } catch (IOException expected) {
            assertEquals("Invalid volume descriptor at sector 16", expected.getMessage());
        }
        assertEquals(1, dev.getReadCount());
    }

    private static final class NoOpBootLog implements BootLog {
        public void debug(String msg) {
        }

        public void debug(String msg, Throwable ex) {
        }

        public void error(String msg) {
        }

        public void error(String msg, Throwable ex) {
        }

        public void fatal(String msg) {
        }

        public void fatal(String msg, Throwable ex) {
        }

        public void info(String msg) {
        }

        public void info(String msg, Throwable ex) {
        }

        public void warn(String msg, Throwable ex) {
        }

        public void warn(String msg) {
        }

        public void setDebugOut(java.io.PrintStream out) {
        }
    }

    private static final class FakeDevice implements FSBlockDeviceAPI {

        private final int firstLbn;
        private final boolean neverTerminate;
        private String identifier = "CD001";
        private int readCount;

        FakeDevice(int firstLbn, boolean neverTerminate) {
            this.firstLbn = firstLbn;
            this.neverTerminate = neverTerminate;
        }

        void setIdentifier(String identifier) {
            this.identifier = identifier;
        }

        int getReadCount() {
            return readCount;
        }

        public int getSectorSize() {
            return SECTOR_SIZE;
        }

        public PartitionTableEntry getPartitionTableEntry() {
            return null;
        }

        public long getLength() {
            return SECTOR_SIZE * 1024L;
        }

        public void flush() {
        }

        public void write(long devOffset, ByteBuffer src) throws IOException {
            throw new IOException("read-only fake device");
        }

        public void read(long devOffset, ByteBuffer dest) throws IOException {
            readCount++;
            final long lbn = devOffset / SECTOR_SIZE;
            final int type = (neverTerminate || (lbn == firstLbn))
                ? ISO9660Constants.VolumeDescriptorType.PRIMARY_DESCRIPTOR
                : ISO9660Constants.VolumeDescriptorType.TERMINATOR;
            final byte[] sector = new byte[SECTOR_SIZE];
            sector[0] = (byte) type;
            final byte[] id = identifier.getBytes("US-ASCII");
            System.arraycopy(id, 0, sector, 1, Math.min(id.length, 5));
            dest.clear();
            dest.put(sector, 0, Math.min(dest.remaining(), SECTOR_SIZE));
            dest.clear();
        }
    }
}
