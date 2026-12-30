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

package org.jnode.test;

import org.jnode.driver.input.KeyboardInterpreterTest;
import org.jnode.driver.serial.console.AsyncSerialConsoleWriterTest;
import org.jnode.driver.serial.console.RawKeyboardReaderTest;
import org.jnode.driver.serial.console.SerialAgentConsoleTest;
import org.jnode.plugin.model.PluginDescriptorModelTest;
import org.jnode.plugin.model.PluginJarTest;
import org.jnode.test.core.HeapHammerTest;
import org.jnode.test.threads.ThreadingTestJUnit4;
import org.jnode.test.util.BCDUtilsTest;
import org.jnode.test.util.BooleanUtilsTest;
import org.jnode.test.util.ByteBufferUtilsTest;
import org.jnode.test.util.CommandWaitTest;
import org.jnode.test.util.EndianUtilsTest;
import org.jnode.test.util.NumberUtilsTest;
import org.jnode.test.util.ObjectArrayIteratorTest;
import org.jnode.test.util.ObjectUtilsTest;
import org.jnode.test.util.TimeUtilsTest;
import org.jnode.test.util.VersionTest;
import org.jnode.vm.classmgr.VmTypeStateTest;
import org.jnode.vm.memmgr.VmHeapManagerOomeTest;
import org.jnode.vm.scheduler.VmThreadSchedulingTest;
import org.jnode.vm.x86.compiler.l1a.X86Level1ACompilerVisitorTest;
import org.jnode.vm.x86.compiler.l1a.X86Level1AItemFactoryBalanceTest;
import org.jnode.vm.x86.compiler.l1a.X86RegisterPoolTest;
import org.jnode.vm.compiler.ir.L2HostTest;
import org.jnode.vm.compiler.ir.L2ModeMatrixTest;
import org.jnode.vm.compiler.ir.L2PipelineTest;
import org.jnode.vm.x86.CompilerUnionPolicyTest;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;
import org.junit.runners.Suite.SuiteClasses;
import org.vmmagic.unboxed.UnboxedComparisonTest;

/**
 * Test suite calling all tests run for the core project.
 * @author ewout
 *
 */
@RunWith(Suite.class)
@SuiteClasses({
    BCDUtilsTest.class,
    BooleanUtilsTest.class,
    ByteBufferUtilsTest.class,
    CommandWaitTest.class,
    EndianUtilsTest.class,
    NumberUtilsTest.class,
    ObjectUtilsTest.class,
    ObjectArrayIteratorTest.class,
    ResourceTest.class,
    SignatureTest.class,
    TimeUtilsTest.class,
    VersionTest.class,
    TryFinallyTest.class,
    VarArgsTest.class,
    ForEachTest.class,
    ViewMethodTest.class,
    DoubleTest.class,
    WaitTest.class,
    JavaCommandParserTest.class,
    ThreadingTestJUnit4.class,
    L2HostTest.class,
    L2ModeMatrixTest.class,
    L2PipelineTest.class,
    X86Level1AItemFactoryBalanceTest.class,
    X86Level1ACompilerVisitorTest.class,
    X86RegisterPoolTest.class,
    X86StreamTest.class,
    VmTypeStateTest.class,
    VmThreadSchedulingTest.class,
    CoreTestSuiteMembershipTest.class,
    CompilerUnionPolicyTest.class,
    PluginDescriptorModelTest.class,
    AsyncSerialConsoleWriterTest.class,
    RawKeyboardReaderTest.class,
    SerialAgentConsoleTest.class,
    KeyboardInterpreterTest.class,
    PluginJarTest.class,
    HeapHammerTest.class,
    VmHeapManagerOomeTest.class,
    UnboxedComparisonTest.class,
}
)
public class CoreTestSuite {

}
