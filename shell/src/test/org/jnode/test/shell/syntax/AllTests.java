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
 
package org.jnode.test.shell.syntax;

import org.jnode.shell.syntax.SharedStackTest;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;

@RunWith(Suite.class)
@Suite.SuiteClasses({ArgumentTypesTest.class, NumericArgumentTypesTest.class,
    HostArgumentTypesTest.class, SystemArgumentTypesTest.class, ArgumentBundleTest.class,
    DefaultTokenizerTest.class,
    DefaultInterpreterSequenceTest.class,
    BackgroundJobTest.class,
    DefaultInterpreterGlobTest.class,
    DefaultInterpreterBuiltinTest.class,
    RedirectFailureCauseTest.class,
    FdRedirectTest.class,
    MuSyntaxTest.class, MuParserTest.class, MuParserTest2.class, MuPresetTest.class,
    SharedStackTest.class, ArgumentMultiplicityTest.class,
    CommandLineTest.class, RepeatSyntaxTest.class, SequenceSyntaxTest.class,
    OptionSyntaxTest.class, PowersetSyntaxTest.class, OptionSetSyntaxTest.class,
    AlternativesSyntaxTest.class, VerbSyntaxTest.class, GroupSyntaxTest.class,
    OptionalSyntaxTest.class, SymbolSyntaxTest.class, EmptySyntaxTest.class,
    DefaultSyntaxManagerTest.class, SyntaxSpecLoaderTest.class,
    XMLSyntaxSpecAdapterTest.class, PluginSyntaxSpecAdapterTest.class })
public class AllTests {

}
