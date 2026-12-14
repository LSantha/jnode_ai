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
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; If not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.vm.compiler;

/**
 * Build-time compile-path flag values.
 *
 * <p>This class is GENERATED at the start of every build by the ant
 * "template" task: the @...@ markers below are replaced with the ant
 * properties of the same name (jnode.properties defaults, overridable
 * with -D via build.sh). The substitution produces plain string literals,
 * so each constant is a compile-time constant of this class.
 *
 * <p>Reading the flags this way, instead of from a class initializer that
 * consults the system properties table, is what makes them reliable. The
 * l237c measurement (see org.jnode.vm.compiler.EarlyFlags) showed that a
 * compile-path clinit can run as the NESTED reader while
 * SystemProperties.&lt;clinit&gt; is still inside preInit, where every
 * property read returns null and the flag silently falls back to its
 * default -- which for MethodInliner.ENABLED meant the bake-time value
 * (inliner off) and the guest value (inliner on) disagreed within one
 * image. A generated literal cannot disagree: the host clinit and the
 * guest clinit both evaluate the same expression over the same literal.
 *
 * <p>Boolean interpretation stays at the call sites, unchanged:
 * !"false".equals(L2_INLINE) for the kill switch (absent-equivalent value
 * is "true", so on unless explicitly false) and "true"-equalsIgnoreCase
 * for the Boolean.getBoolean-style flags.
 *
 * <p>The fields are deliberately NOT final. A static final String
 * initialized with a literal is a JLS compile-time constant, so javac
 * copies its value into every class that reads it (measured 2026-10-09:
 * MethodInliner's clinit held ldc "false" compiled on a previous build,
 * and the next build recompiled only this generated file -- leaving the
 * inliner stuck at the old flag even though the regenerated source said
 * "true"). Dropping final forces consumers to emit getstatic, so a flag
 * change takes effect with a recompile of this class alone.
 *
 * @author Levente S\u00e1ntha
 */
public final class CompilerFlags {

    private CompilerFlags() {
    }

    /** jnode.l2.inline: "false" disables MethodInliner entirely. */
    public static String L2_INLINE = "@jnode.l2.inline@";

    /** jnode.l2.inline.dump: "true" prints every spliced call site. */
    public static String L2_INLINE_DUMP = "@jnode.l2.inline.dump@";

    /** jnode.l2.ssatag: "true" logs SSA tagging. */
    public static String L2_SSATAG = "@jnode.l2.ssatag@";

    /** jnode.l2.bce: "false" disables the array bounds-check elision pass. */
    public static String L2_BCE = "@jnode.l2.bce@";

    /** jnode.l2.trace: "true" enables the in-VM boot-log trace of the pass. */
    public static String L2_BCE_TRACE = "@jnode.l2.trace@";

    /** jnode.l2.bcedbg: "true" enables IRRangeAnalysis debug prints. Compile
     * path flags must never read system properties at runtime: the boot's
     * nested on-demand compiles can run while SystemProperties.<clinit> is
     * still inside preInit (see class header). */
    public static String L2_BCEDBG = "@jnode.l2.bcedbg@";

    /** jnode.l2.trapreg: "false" reverts the OPT-14/ANCHOR-L2-249 trap
     * precision in forcedSpills -- trap-only quads (array ops, field loads,
     * dividing operations) stop forcing stack homes on ranges that merely
     * span them; only real calls keep the rule, and ranges live-in to a
     * same-frame handler region are forced instead. "true" (default) keeps
     * the precise rule on. */
    public static String L2_TRAPREG = "@jnode.l2.trapreg@";

    /** jnode.l2.arrayforce: "false" drops the OPT-14 (ANCHOR-L2-249) rule
     * (d) in forcedSpills -- array-quad operands (ref, index, store value)
     * stop taking forced stack homes and keep their register allocation,
     * which removes the per-access spill around every array quad in a loop
     * (measured on MiniSieve#storeLoop: one loop RMW recovered). The rule
     * exists because rule-(d)-off boots (2026-11-07 bisection) corrupted
     * the IR machinery; the clobber mechanism is the ANCHOR-L2-252
     * base/value temp collision in the 4-byte array-store cube, fixed in
     * GenericX86CodeGenerator, so "false" is expected to be boot-green with
     * that fix in. "true" (default) keeps the operands forced. */
    public static String L2_ARRAYFORCE = "@jnode.l2.arrayforce@";

    /** jnode.l2.branchfold: "false" disables the SCCP-lite branch fold
     * (ANCHOR-L2-255): constant-true conditional branches are NOT rewritten
     * to unconditional branches and unreachable blocks are NOT swept. Used
     * to bisect the optimization. "true" (default) folds constant branches
     * and sweeps unreachable blocks after deSSA. */
    public static String L2_BRANCHFOLD = "@jnode.l2.branchfold@";

    /** jnode.l2.coldfast: "true" (default) skips the expensive interval
     * range analysis (IRRangeAnalysis.buildInState) for methods whose
     * bytecode is smaller than jnode.l2.coldfast.bytes (default 64). Those
     * methods still get every other pass (SSA, folding, DCE, deSSA,
     * allocation, emission), only bounds-check elision is skipped -- the
     * interval analysis costs more than it saves on tiny methods, and it is
     * the dominant per-method JIT cost for them (seen in guest KDB during
     * long L2 compiles). "false" runs the analysis for every method. */
    public static String L2_COLDFAST = "@jnode.l2.coldfast@";

    /** jnode.l2.coldfast.bytes: the size threshold (in bytecode bytes) under
     * which the range analysis is skipped when jnode.l2.coldfast is on.
     * Default 64. Methods at or above this size always get the analysis. */
    public static String L2_COLDFAST_BYTES = "@jnode.l2.coldfast.bytes@";

    /** jnode.l2.coalesce: "false" disables cross-block copy coalescing
     * (ANCHOR-L2-257): a copy x = y is NOT rewritten to use y directly when
     * y has exactly one def in the whole CFG and that def's block dominates
     * the copy's block. Used to bisect the optimization. "true" (default)
     * coalesces such copies and removes their traffic. */
    public static String L2_COALESCE = "@jnode.l2.coalesce@";

    /** jnode.dump.methodmap: "true" logs the bootstrap method map. */
    public static String L2_DUMP_METHODMAP = "@jnode.dump.methodmap@";
}
