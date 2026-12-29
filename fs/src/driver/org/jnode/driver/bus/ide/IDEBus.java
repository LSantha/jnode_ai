/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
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
 
package org.jnode.driver.bus.ide;

import javax.naming.NameNotFoundException;
import javax.naming.NamingException;
import org.apache.log4j.Logger;
import org.jnode.driver.Bus;
import org.jnode.driver.Device;
import org.jnode.driver.DriverException;
import org.jnode.driver.bus.ide.command.IDEIdCommand;
import org.jnode.naming.InitialNaming;
import org.jnode.system.resource.IRQHandler;
import org.jnode.system.resource.IRQResource;
import org.jnode.system.resource.ResourceManager;
import org.jnode.system.resource.ResourceNotFreeException;
import org.jnode.util.NumberUtils;
import org.jnode.util.Queue;
import org.jnode.util.QueueProcessor;
import org.jnode.util.QueueProcessorThread;
import org.jnode.util.TimeUtils;
import org.jnode.util.TimeoutException;

/**
 * @author epr
 */
public class IDEBus extends Bus implements IDEConstants, IRQHandler,
    QueueProcessor<IDECommand> {

    /**
     * My logger
     */
    private static final Logger log = Logger.getLogger(IDEBus.class);

    private static final long WAIT_QUANTUM_MS = 1000;

    private final IRQResource irqRes;

    /**
     * The command queue for IDE commands
     */
    private final Queue<IDECommand> commandQueue = new Queue<IDECommand>();

    /**
     * The command that is currently being processed
     */
    private IDECommand currentCommand;

    /**
     * The worker thread for the command queue
     */
    private final QueueProcessorThread<IDECommand> queueProcessor;

    /**
     * IO Accessor
     */
    private final IDEIO io;

    /**
     * Is the the primary (true) or secondary (false) channel
     */
    private final boolean primary;

    /**
     * Name of this bus
     */
    private final String name;

    /**
     * Create a new instance
     */
    protected IDEBus(Device parent, boolean primary)
        throws IllegalArgumentException, DriverException, ResourceNotFreeException {
        super(parent);
        this.name = parent.getId() + ':' + (primary ? "primary" : "secondary");
        this.primary = primary;
        IDEDeviceFactory factory;
        try {
            factory = IDEDriverUtils.getIDEDeviceFactory();
        } catch (NamingException ex) {
            throw new DriverException(ex);
        }
        this.io = factory.createIDEIO(parent, primary);

        // Register the irq handler
        final ResourceManager rm;
        try {
            rm = InitialNaming.lookup(ResourceManager.NAME);
        } catch (NameNotFoundException ex) {
            throw new ResourceNotFreeException("Cannot find ResourceManager",
                ex);
        }
        irqRes = rm.claimIRQ(parent, io.getIrq(), this, true);
        // Reset the controller
        softwareReset();
        // Run the IDE channels entirely interrupt-free: every command
        // polls for completion (see the command classes). This removes
        // the whole class of lost/misrouted completion interrupts.
        io.setControlReg(CTR_NIEN);
        // Create and start the queue processor
        queueProcessor = new QueueProcessorThread<IDECommand>(name, commandQueue, this);
        queueProcessor.start();

    }

    /**
     * Add the given command to the queue of commands to be executed.
     *
     * @param command
     */
    public void execute(IDECommand command) {
        commandQueue.add(command);
    }

    /**
     * Add the given command to the queue of commands to be executed and wait
     * for the command to finish.
     *
     * The wait is event driven: the queue processor thread executes the
     * command and calls notifyFinished() itself, so the completion notify
     * does not depend on an IRQ delivery or a scheduler reschedule. The
     * waitUntilFinished() wait runs in bounded quanta up to the deadline
     * with the finished flag rechecked between quanta, so a lost
     * completion wakeup cannot hang the caller past the timeout.
     *
     * @param command
     * @param timeout Maximum time to wait
     * @throws InterruptedException
     * @throws TimeoutException
     */
    public void executeAndWait(IDECommand command, long timeout)
        throws InterruptedException, TimeoutException {
        execute(command);
        if (command.isFinished()) {
            return;
        }
        if (timeout <= 0) {
            command.waitUntilFinished(timeout);
            return;
        }
        final long deadline = System.currentTimeMillis() + timeout;
        while (!command.isFinished()) {
            final long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                throw new TimeoutException("timeout");
            }
            try {
                command.waitUntilFinished(Math.min(remaining, WAIT_QUANTUM_MS));
            } catch (TimeoutException ex) {
                if (!command.isFinished()
                    && System.currentTimeMillis() >= deadline) {
                    throw ex;
                }
            }
        }
    }

    /**
     * Stop this processor.
     */
    public void stop() {
        queueProcessor.stopProcessor();
        irqRes.release();
        io.release();
    }

    /**
     * Handle the IDE interrupt.
     *
     * @param irq
     */
    public void handleInterrupt(int irq) {
        final IDECommand cmd = currentCommand;
        //log.debug("IDE IRQ " + irq + " cmd=" + cmd);
        if (cmd == null) {
            // Stray interrupt with no command in flight. Read the Status
            // register to de-assert INTRQ: leaving the level asserted makes
            // level-triggered lines (e.g. PCI IDE IRQ14/15) re-fire forever.
            io.getStatusReg();
            if (log.isDebugEnabled()) {
                log.debug("Unknown IDE IRQ " + irq + " status 0x" + NumberUtils.hex(io.getAltStatusReg(), 2));
            }
        } else {
            try {
                cmd.handleIRQ(this, io);
                // Acknowledge any interrupt level the handler did not
                // consume (e.g. no-op handlers for polling commands);
                // an unquenchable level would otherwise refire forever.
                io.getStatusReg();
                if (cmd.isFinished()) {
                    this.currentCommand = null;
                }
            } catch (TimeoutException ex) {
                log.error("Timeout in handleIRQ of " + cmd);
                this.currentCommand = null;
                cmd.setError(ERR_ABORT);
            }
        }
    }

    /**
     * Probe for the existence of a given IDE device.
     *
     * @param master
     * @return the found IDEDriveDescriptor
     * @throws InterruptedException
     */
    public IDEDriveDescriptor probe(boolean master) throws InterruptedException {

        final String ideId = name + "." + (master ? "master" : "slave");
        log.debug("Probing " + ideId);
        if (!selectDrive(master)) {
            // Cannot select, so we give up
            log.debug("Cannot select drive " + ideId);
            return null;
        }

        // Interrupts stay disabled (full polling mode)
        io.setControlReg(CTR_NIEN);

        // First try a normal IDE Identify command
        IDEIdCommand cmd = new IDEIdCommand(primary, master, false);
        try {
            executeAndWait(cmd, IDE_TIMEOUT);
        } catch (TimeoutException ex) {
            // Do nothing, handled later
        }
        if (cmd.isFinished()) {
            final IDEDriveDescriptor result = cmd.getResult();
            if (result != null) {
                return result;
            } else {
                if (!cmd.isPacketResponse()) {
                    // Not an ATAPI response, try it anyway.
                    log.debug("NON-Packet response from ID command");
                } else {
                    log.debug("Packet response from ID command");
                }
            }
        } else {
            // Finish the command
            cmd.setError(ERR_ABORT);
            // Force a reset of any IRQ
            final int state = io.getStatusReg();
            // Timeout
            log.debug("Timeout of " + ideId + " state=" + NumberUtils.hex(state));
            return null;
        }

        // Clear any interrupts
        io.getStatusReg();
        // Interrupts stay disabled (full polling mode)
        io.setControlReg(CTR_NIEN);

        // IDE Identify failed, do an ATAPI Identify
        cmd = new IDEIdCommand(primary, master, true);
        try {
            executeAndWait(cmd, IDE_TIMEOUT);
        } catch (TimeoutException ex1) {
            // Do nothing, handled later
        }
        // Force a reset of any IRQ
        io.getStatusReg();
        // Good result?
        if (cmd.isFinished()) {
            return cmd.getResult();
        } else {
            // Finish the command
            cmd.setError(ERR_ABORT);
            log.debug("Probe of " + ideId + " done, return null");
            // No device found
            return null;
        }
    }

    /**
     * Reset both devices on this channel and clear any pending state.
     * Used to recover from commands that timed out and may have left the
     * device (emulator) with a latched interrupt or pending data phase.
     *
     * NOTE: there is an inherent, narrow race against the queue processor
     * thread assigning {@link #currentCommand} in {@link #process()}.
     * Callers must only invoke this method after the command they waited
     * for has timed out AND must expect that a concurrently queued command
     * may be aborted by the software reset; the retry issued by the caller
     * re-serializes execution afterwards.
     */
    public void resetChannel() {
        softwareReset();
        // Re-disable interrupts after the reset; softwareReset() leaves
        // the channel with CTR_BLANK (interrupts enabled) which is not
        // what polling-mode code expects.
        io.setControlReg(CTR_NIEN);
        this.currentCommand = null;
    }

    protected void softwareReset() {
        // Set reset
        io.setControlReg(CTR_SRST);
        TimeUtils.sleep(5);
        // Reset reset
        io.setControlReg(CTR_BLANK);
        // ACS-4: at least 400ns with SRST de-asserted before the bus is sampled
        for (int i = 0; i < 4; i++) {
            io.getAltStatusReg();
        }
        // Wait until not busy (a device may take up to 31s per ACS-4; bound at IDE_TIMEOUT here)
        try {
            io.waitUntilStatus(ST_BUSY, 0, IDE_TIMEOUT, "softwareReset");
        } catch (TimeoutException ex) {
            log.info("Software reset of ide " + (primary ? "pri" : "sec")
                + " did not clear BSY/settle: " + ex.getMessage());
        }
        // ACS-4 diagnostic signature: ATA (CL=0x00 CH=0x00), ATAPI (CL=0x14 CH=0xEB)
        final int sc = io.getSectorCountReg();
        final int sn = io.getLbaLowReg();
        final int cl = io.getLbaMidReg();
        final int ch = io.getLbaHighReg();
        log.debug("Software reset signature SC=0x" + NumberUtils.hex(sc, 2)
            + " SN=0x" + NumberUtils.hex(sn, 2)
            + " CL=0x" + NumberUtils.hex(cl, 2)
            + " CH=0x" + NumberUtils.hex(ch, 2)
            + (((cl == 0x14) && (ch == 0xEB)) ? " (ATAPI)" : " (ATA)"));
        this.currentCommand = null;
    }

    /**
     * Select the master of slave drive
     *
     * @param master
     * @return True if the controller accepted the setting, false otherwise.
     */
    protected final boolean selectDrive(boolean master) {
        final int select = SEL_BLANK
            | (master ? SEL_DRIVE_MASTER : SEL_DRIVE_SLAVE);
        io.setSelectReg(select);
        // Wait a while
        TimeUtils.sleep(200);
        return (io.getSelectReg() == select);
    }

    /**
     * Is the current register state a packet response.
     *
     * @return if the current register state is a packet response
     */
    protected boolean isPacketResponse() {
        final int sectCount = io.getSectorCountReg();
        final int lbaLow = io.getLbaLowReg();
        final int lbaMid = io.getLbaMidReg();
        final int lbaHigh = io.getLbaHighReg();
        io.getSelectReg();
        return ((sectCount == 0x01) && (lbaLow == 0x01) && (lbaMid == 0x14) && (lbaHigh == 0xEB));
    }

    /**
     * Write data towards the device.
     * If the length is longer then the byte-array, 0 bytes are padded
     * after the byte-array.
     *
     * @param src
     * @param ofs
     * @param length
     */
    public final void writeData(byte[] src, int ofs, int length) {
        final int srcLen = src.length - ofs;
        int len = Math.min(length, srcLen);
        //waitUntilNotBusy();
        for (; len > 0; len -= 2, length -= 2) {
            final int v0 = src[ofs++] & 0xFF;
            final int v1 = src[ofs++] & 0xFF;
            io.setDataReg(v0 | (v1 << 8));
        }
        // Send padding
        for (; length > 0; length -= 2) {
            io.setDataReg(0);
        }
    }

    /**
     * Read data from the device.
     *
     * @param dst
     * @param ofs
     * @param length
     */
    public final void readData(byte[] dst, int ofs, int length) {
        final int srcLen = dst.length - ofs;
        int len = Math.min(length, srcLen);
        //waitUntilNotBusy();
        for (; len > 0; len -= 2, length -= 2) {
            final int v = io.getDataReg();
            dst[ofs++] = (byte) (v & 0xFF);
            dst[ofs++] = (byte) ((v >> 8) & 0xFF);
        }
        // Receive padding
        for (; length > 0; length -= 2) {
            io.getDataReg();
        }
    }

    /**
     * Process an IDE command from our queue.
     *
     * @see org.jnode.util.QueueProcessor#process(java.lang.Object)
     */
    public void process(IDECommand cmd) /*throws Exception*/ {
        // Wait until the controller is not busy anymore
        if (io.isBusy()) {
            try {
                io.waitUntilStatus(ST_BUSY, 0, IDE_DATA_XFER_TIMEOUT, null);
            } catch (TimeoutException ex) {
                log.debug("Controller still busy");
            }
        }

        // If there is a current command active, wait for it.
        final IDECommand current = this.currentCommand;
        if (current != null) {
            if (!current.isFinished()) {
                log.debug("process: wait for current.isFinished");
                try {
                    current.waitUntilFinished(IDE_DATA_XFER_TIMEOUT);
                } catch (InterruptedException ex) {
                    // Ignore
                } catch (TimeoutException ex) {
                    // Ignore
                }
            }
            if (!current.isFinished()) {
                log.error("Last command not finished in time: " + current + " error " + current.hasError());
                current.setError(ERR_ABORT);
                softwareReset();
            }
        }

        this.currentCommand = cmd;
        try {
            io.getStatusReg(); // Flush any pending IRQ
            cmd.setup(IDEBus.this, io);
            this.currentCommand = null;
        } catch (TimeoutException ex) {
            log.error("Timeout in setup of " + cmd + ": " + ex.getMessage());
            if ((io.getAltStatusReg() & ST_ERROR) != 0) {
                cmd.setError(io.getErrorReg());
            } else {
                cmd.setError(ERR_ABORT);
            }
            this.currentCommand = null;
        }
    }
}
