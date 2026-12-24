/*
 * $Id$
 *
 * Copyright (C) 2003-2026 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published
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

package sun.management;

import org.jnode.vm.VmSystem;

/**
 * JNode native replacement for sun.management.OperatingSystemImpl.
 */
class NativeOperatingSystemImpl {
    private static long getCommittedVirtualMemorySize(OperatingSystemImpl instance) {
        return -1;
    }
    private static long getTotalSwapSpaceSize(OperatingSystemImpl instance) {
        return 0;
    }
    private static long getFreeSwapSpaceSize(OperatingSystemImpl instance) {
        return 0;
    }
    private static long getProcessCpuTime(OperatingSystemImpl instance) {
        return -1;
    }
    private static long getFreePhysicalMemorySize(OperatingSystemImpl instance) {
        return VmSystem.freeMemory();
    }
    private static long getTotalPhysicalMemorySize(OperatingSystemImpl instance) {
        return VmSystem.totalMemory();
    }
    private static long getOpenFileDescriptorCount(OperatingSystemImpl instance) {
        return 0;
    }
    private static long getMaxFileDescriptorCount(OperatingSystemImpl instance) {
        return 0;
    }
    private static double getSystemCpuLoad(OperatingSystemImpl instance) {
        return -1.0;
    }
    private static double getProcessCpuLoad(OperatingSystemImpl instance) {
        return -1.0;
    }
    private static void initialize() {
    }
}
