/*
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

import java.io.FileWriter;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * L2 oracle driver. This class is scaffolding and always runs on the
 * production compiler (it uses try/catch + reflection, which L2 cannot
 * compile yet). It force-compiles {@link Probes} with L2 (unless "noforce"
 * is passed or the VmType API is absent, i.e. host JDK), invokes the case
 * table reflectively, and writes one line per case to the output file:
 * {@code method|args|result} where result is a hex bit pattern
 * (I:/J:/F:/D:) or {@code EX:class} (message stripped: texts differ per VM).
 * Usage: java OracleDriver <out.txt> [noforce|aot]
 * <p>aot = noforce with a {@code mode|aot} label (F4): nothing is ever
 * force-compiled, so results are read back from the code the bootimage
 * already carries; the scoreboard requires the {@code force|-1} header.
 */
public class OracleDriver {

    static final String[][] CASES = {
        {"add_iii", "1", "2"},
        {"add_iii", "2147483647", "1"},
        {"add_iii", "-2147483648", "-1"},
        {"sub_iii", "-2147483648", "1"},
        {"mul_iii", "1000000", "1000000"},
        {"div_iii", "7", "3"},
        {"div_iii", "-2147483648", "-1"},
        {"div_iii", "1", "0"},
        {"rem_iii", "7", "3"},
        {"rem_iii", "1", "0"},
        {"rem_iii", "-7", "3"},
        {"shl_iii", "1", "33"},
        {"shl_iii", "-1", "31"},
        {"add_jjj", "1", "2"},
        {"add_jjj", "9223372036854775807", "1"},
        {"mul_jjj", "4294967296", "4294967296"},
        {"mul_jjj", "-9223372036854775808", "-1"},
        {"div_jjj", "7", "3"},
        {"div_jjj", "-9223372036854775808", "-1"},
        {"div_jjj", "1", "0"},
        {"rem_jjj", "7", "3"},
        {"rem_jjj", "1", "0"},
        {"add_ddd", "0.1", "0.2"},
        {"add_ddd", "1.5", "2.25"},
        {"mul_ddd", "3.0", "0.1"},
        {"id_d", "1.5"},
        {"id_d", "0.1"},
        {"ret15_d"},
        {"addCC_d"},
        {"dstoreVar_d", "0,0,0", "1", "1.5"},
        {"tryCatchDiv", "10", "2"},
        {"tryCatchDiv", "10", "0"},
        {"tryCatchOob", "1,2,3", "1"},
        {"tryCatchOob", "1,2,3", "7"},
        {"deadThrowObserved", "1,2,3", "1"},
        {"deadThrowObserved", "1,2,3", "7"},
        {"deadThrowObserved", "1,2,3", "0"},
        {"divInTry", "10", "2"},
        {"divInTry", "10", "0"},
        {"divAfterAdd", "10", "3"},
        {"divAfterAdd", "10", "0"},
        {"handlerAlwaysExec", "1,2,3", "1", "1"},
        {"handlerAlwaysExec", "1,2,3", "7", "1"},
        {"handlerAlwaysExec", "1,2,3", "7", "0"},
        {"b1HandlerPhi", "0"},
        {"b1HandlerPhi", "5"},
        {"d2iRounding", "3.7"},
        {"d2iRounding", "-3.7"},
        {"d2iNaN", "NaN"},
        {"d2iInf", "Infinity"},
        {"d2iInf", "-Infinity"},
        {"f2lRounding", "3.7"},
        {"f2lRounding", "-3.7"},
        {"f2lNaN", "NaN"},
        {"d2lNaN", "NaN"},
        {"d2lInf", "Infinity"},
        {"d2lInf", "-Infinity"},
        {"lcmpSpill", "0", "1"},
        {"lcmpSpill", "0", "4886718345"},
        {"lcmpSpill", "0", "4886718346"},
        {"lcmpSpill", "0", "9223372036854775807"},
        {"lcmpSpill", "1", "-1"},
        {"tryFinally", "5"},
        {"baIOB", "1"},
        {"baIOB", "7"},
        {"caIOB", "1"},
        {"saIOB", "1"},
        {"blnArr", "5"},
        {"castStr", "0"},
        {"instStr", "5"},
        {"instanceofNullInit"},
        {"swTable", "2"},
        {"swTable", "9"},
        {"swLookup", "10000"},
        {"swBig", "1"},
        {"swBig", "8"},
        {"swBig", "99"},
        {"multiArr"},
        {"syncThrow", "5"},
        {"syncThrow", "0"},
        {"istoreVar_aiii", "0,0,0", "1", "7"},
        // ANCHOR-L2-182: no CASES row for casOfs_iio on purpose -- the driver
        // cannot build an org.vmmagic.unboxed.Address/Offset argument, so a
        // value row would only ever report DRIVER-EX on both sides. C6 is a
        // REFUSAL TO COMPILE, not a wrong value, so its guard is the
        // probe-census FAILED==0 gate (pre-fix the method throws
        // "Offset temp collides with dst"), not a value comparison.
        // ANCHOR-L2-181: constant-null field access (both sides throw NPE --
        // no-divergence check; the CONSTREFFIELD census lint is the proof)
        {"nullFieldRead"},
        {"nullFieldWrite", "7"},
        // ANCHOR-L2-225: constant-null arraylength (both sides throw NPE --
        // no-divergence check; the probe-census FAILED==0 gate is the red)
        {"nullArrayLength"},
        // ANCHOR-L2-171: pushed-operand-live-across-iinc (Properties.loadConvert)
        {"postIncrRead_aii", "10,20,30,40", "1"},
        {"postIncrLoop_aii", "10,20,30,40", "3"},
        {"postIncrLoop_aii", "1,2,3,4,5", "5"},
        {"postIncrLoopStore_aii", "0,0,0,0", "3"},
        {"postIncrRead_aii", "10,20,30,40", "0"},
        {"postIncrStore_aiii", "0,0,0,0", "1", "7"},
        {"postIncrStore_aiii", "0,0,0,0", "0", "5"},
        // ANCHOR-L2-193: loop condition in the method's first block, so the
        // header's only CFG predecessor is the back edge and no phi was
        // placed for the loop-carried parameter. Host returns -1 (v runs
        // 7,5,3,1,-1); broken L2 returns 7. The array-element trip counter
        // keeps the broken build terminating, so this is a wrong value and
        // not a guest hang.
        {"entryWhile_ia", "7", "1000"},
        {"entryWhile_ia", "-1", "1000"},
        {"entryWhile_ia", "0", "1000"},
        {"entryWhile_ia", "8", "1000"},
        {"entryWhile_ia", "7", "2"},
        {"dld_d", "0,0,0", "1"},
        {"newDlen_d", "3"},
        {"sumA_aji", "1,2,3,4"},
        {"sumA_aji", ""},
        {"virt_base", "10", "5"},
        {"newfield", "10"},
        {"virt_sub", "10", "5"},
        {"virt_fin", "10", "5"},
        {"iface_add", "10", "5"},
        {"wadd_iii", "1", "2"},
        {"wadd_iii", "-1", "2"},
        {"wadd_iii", "2147483647", "1"},
        {"wsub_iii", "5", "8"},
        {"wsub_iii", "0", "1"},
        {"wand_iii", "0xF0F0F0F0", "0x0F0F0F0F"},
        {"wand_iii", "-1", "12345"},
        {"wor_iii", "0xF0F0F0F0", "0x0F0F0F0F"},
        {"wxor_iii", "-1", "0x0F0F0F0F"},
        {"wnot_ii", "0"},
        {"wnot_ii", "-1"},
        {"wlsh_iii", "1", "3"},
        {"wlsh_iii", "1", "31"},
        {"wlsh_iii", "-1", "1"},
        {"wrshl_iii", "-1", "1"},
        {"wrshl_iii", "256", "3"},
        {"wrsha_iii", "-256", "3"},
        {"wrsha_iii", "-1", "1"},
        {"wsign_iii", "-5", "-7"},
        {"wsign_iii", "-2147483648", "-1"},
        {"wlt_iii", "-1", "1"},
        {"wlt_iii", "1", "2"},
        {"wlt_iii", "5", "5"},
        {"wle_iii", "5", "5"},
        {"wle_iii", "-1", "1"},
        {"wgt_iii", "2", "1"},
        {"wge_iii", "-1", "-1"},
        {"weq_iii", "-1", "-1"},
        {"weq_iii", "1", "2"},
        {"wne_iii", "1", "2"},
        {"wslt_iii", "-1", "1"},
        {"wslt_iii", "1", "-1"},
        {"wslt_iii", "-2", "-1"},
        {"wsle_iii", "-1", "-1"},
        {"wzero_ii", "5"},
        {"wone_ii", "41"},
        {"wmax_ii", "0"},
        {"wmax_ii", "1"},
        {"wiszero_ii", "0"},
        {"wiszero_ii", "7"},
        {"wismax_ii", "-1"},
        {"wismax_ii", "0"},
        {"wtol_j", "1"},
        {"wtol_j", "-1"},
        {"altoi_ji", "1"},
        {"altoi_ji", "8589934591"},
        {"altoi_ji", "-1"},
        // ANCHOR-L2-258: nested-loop deSSA reset and its large-integer users.
        {"multiplyToLenReset"},
        {"bigIntegerMultiplyCheck"},
        {"bigIntegerPrimeCheck"},
        // ANCHOR-L2-259: an inlined phi result has multiple deSSA defs;
        // the last edge must not turn its branch into a constant.
        {"mergedBranchDate_jiii", "1400", "3", "1"},
        {"mergedBranchDate_jiii", "1401", "3", "1"},
        {"mergedBranchDate_jiii", "1404", "3", "1"},
        {"aadd_iii", "100", "20"},
        // ANCHOR-L2-137: complex-shape probes (loops, nested handlers,
        // finally, table/lookup switches, long accumulators).
        {"loopLongTryFinally", "5"},
        {"loopLongTryFinally", "0"},
        {"loopLongTryFinally", "10"},
        {"nestedCatchLong", "5"},
        {"nestedCatchLong", "-3"},
        {"switchLongLoop", "5"},
        {"switchLongLoop", "0"},
        {"switchLongLoop", "10"},
        {"lookupLongTry", "-1"},
        {"lookupLongTry", "0"},
        {"lookupLongTry", "2"},
        {"lookupLongTry", "9"},
        {"finallyThrowsLong", "5"},
        {"finallyThrowsLong", "0"},
        {"loopSwitchLong", "5"},
        {"loopSwitchLong", "0"},
        {"loopSwitchLong", "10"},
        // ANCHOR-L2-160: getstatic shapes behind the force-only
        // Class/ClassLoader failures and the boot crash's null
        // java.* static array.
        {"staticsOwn_i", "1"},
        {"staticsOwn_i", "2"},
        {"staticsNested_i", "1"},
        {"staticsNested_i", "3"},
        {"staticsArray_i", "0"},
        {"staticsArray_i", "2"},
        {"staticsMixed_j", "1"},
        {"staticsMixed_j", "5"},
        {"classLiteral_i", "0"},
        {"classLiteral_i", "2"},
        {"classLiteral_i", "4"},
        {"classLiteral_i", "5"},
        {"classLiteralValue_i", "0"},
        {"classLiteralValue_i", "1"},
        {"nestedClinit_i", "0"},
        {"nestedClinit_i", "1"},
        {"nestedClinitSuper_i", "0"},
        {"nestedClinitSuper_i", "1"},
        // ANCHOR-L2-167: FP arithmetic + remainder (report invariant 6 had
        // no FP coverage at all).
        {"fArith_f", "3.5", "1.25"},
        {"fArith_f", "-7.25", "2.5"},
        {"fArith_f", "0.0", "3.0"},
        {"dArith_d", "3.5", "1.25"},
        {"dArith_d", "-7.25", "2.5"},
        {"fRem_f", "7.5", "2.0"},
        {"fRem_f", "-7.5", "2.0"},
        {"dRem_d", "7.5", "2.0"},
        {"dRem_d", "-7.5", "2.0"},
        {"fChain_f", "2.5"},
        {"fChain_f", "-1.75"},
        {"fConstLeft_f", "2.0"},
        {"fConstLeft_f", "-0.5"},
        {"dConstLeft_d", "2.0"},
        {"staticFloatBits"},
        // ANCHOR-L2-232: D2 grid holes (deep review section 6, wave D item
        // 2). Signed zero: identity + arithmetic + array-barrier constants;
        // IEEE requires -0.0 + 0.0 == +0.0 while -0.0 * 3.0 stays -0.0, so
        // any sign loss or sign fabrication shows in the bits.
        {"id_d", "-0.0"},
        {"idf_f", "-0.0"},
        {"idf_f", "0.0"},
        {"add_ddd", "-0.0", "0.0"},
        {"add_ddd", "-0.0", "-0.0"},
        {"mul_ddd", "-0.0", "3.0"},
        {"negZeroConst_d"},
        {"negZeroConst_f"},
        // ANCHOR-L2-232: LREM through the shared Java helper (ANCHOR-L2-080)
        // against MIN/-1 -- the JLS result is 0, the raw idiv/#DE would be
        // EX (the int trap is retired; the helper must not repeat it). The
        // negative-divisor row pins the sign of a negative remainder.
        {"rem_jjj", "-9223372036854775808", "-1"},
        {"rem_jjj", "-7", "-3"},
        // ANCHOR-L2-232: byte/char/short value bounds -- parameter reads
        // (char must widen unsigned) and i2b/i2c/i2s truncations.
        {"bRead_i", "-128"},
        {"bRead_i", "127"},
        {"bRead_i", "-1"},
        {"bRead_i", "0"},
        {"cRead_i", "0"},
        {"cRead_i", "65535"},
        {"cRead_i", "65534"},
        {"cRead_i", "32768"},
        {"sRead_i", "-32768"},
        {"sRead_i", "32767"},
        {"sRead_i", "-1"},
        {"bTrunc_i", "127", "1"},
        {"bTrunc_i", "-128", "-1"},
        {"bTrunc_i", "64", "64"},
        {"cTrunc_i", "65535", "1"},
        {"cTrunc_i", "40000", "30000"},
        {"sTrunc_i", "32767", "2"},
        {"sTrunc_i", "-32768", "2"},
        // ANCHOR-L2-232: looped successful checkcast (H5 shape x trip count).
        {"loopCast_i", "1"},
        {"loopCast_i", "5"},
        {"loopCast_i", "100"},
        // ANCHOR-L2-232: shift-count sweeps -- counts arrive in a register,
        // unmasked, and JLS masks to 5 bits (int) / 6 bits (long) so 32 == 0,
        // 64 == 0, -1 == 31 / 63. Arithmetic vs logical and negative
        // dividends pin SAR vs SHR.
        {"shl_iii", "1", "0"},
        {"shl_iii", "1", "31"},
        {"shl_iii", "1", "32"},
        {"shl_iii", "1", "33"},
        {"shl_iii", "-1", "32"},
        {"shl_iii", "1", "-1"},
        {"shr_iii", "-256", "1"},
        {"shr_iii", "-1", "1"},
        {"shr_iii", "-1", "31"},
        {"shr_iii", "-1", "32"},
        {"shr_iii", "-1", "33"},
        {"shr_iii", "1024", "32"},
        {"shr_iii", "-256", "0"},
        {"shr_iii", "-256", "-1"},
        {"ushr_iii", "-1", "1"},
        {"ushr_iii", "-1", "31"},
        {"ushr_iii", "-1", "32"},
        {"ushr_iii", "-1", "33"},
        {"ushr_iii", "-1", "0"},
        {"ushr_iii", "-1", "-1"},
        {"lshl_jji", "1", "0"},
        {"lshl_jji", "1", "32"},
        {"lshl_jji", "1", "63"},
        {"lshl_jji", "1", "64"},
        {"lshl_jji", "1", "65"},
        {"lshl_jji", "-1", "63"},
        {"lshr_jji", "-1", "1"},
        {"lshr_jji", "-1", "63"},
        {"lshr_jji", "-1", "64"},
        {"lshr_jji", "-1", "65"},
        {"lshr_jji", "-9223372036854775808", "1"},
        {"lushr_jji", "-1", "1"},
        {"lushr_jji", "-1", "63"},
        {"lushr_jji", "-1", "64"},
        {"lushr_jji", "-1", "0"},
    };

    /**
     * Methods that cannot link under L2 yet (missing backend feature, not
     * a wrong-code bug): sync_add carries an exception table and handler
     * tables are not emitted (C7). They run here to cover the L1-fallback
     * path and value correctness; the forced section above must stay
     * fully L2 (a throw there aborts the batch and would silently mix
     * L2/L1 rows, voiding the oracle).
     */
    static final String[][] FALLBACK_CASES = {
        {"sync_add", "10", "5"},
    };

    /**
     * Disassemble one Probes method with the L2 test compiler into a file.
     * Host-safe: prints a marker when the VmType API is absent.
     */
    static void disasm(String methodName, String outPath) {
        try {
            Class<?> vmTypeClz = Class.forName("org.jnode.vm.classmgr.VmType");
            Class<?> vmMethodClz = Class.forName("org.jnode.vm.classmgr.VmMethod");
            Object type = vmTypeClz.getMethod("fromClass", Class.class).invoke(null, Probes.class);
            int n = ((Integer) vmTypeClz.getMethod("getNoDeclaredMethods").invoke(type)).intValue();
            Object target = null;
            java.lang.reflect.Method getNameM = null;
            for (int i = 0; i < n; i++) {
                Object m = vmTypeClz.getMethod("getDeclaredMethod", int.class)
                    .invoke(type, Integer.valueOf(i));
                if (getNameM == null) {
                    getNameM = m.getClass().getMethod("getName");
                    getNameM.setAccessible(true);
                }
                String nm = (String) getNameM.invoke(m);
                if (methodName.equals(nm)) {
                    target = m;
                }
            }
            if (target == null) {
                throw new NoSuchMethodException(methodName);
            }
            Object loader = vmTypeClz.getMethod("getLoader").invoke(type);
            java.io.PrintWriter out = new java.io.PrintWriter(new FileWriter(outPath), true);
            try {
                loader.getClass().getMethod("disassemble", vmMethodClz, int.class, boolean.class,
                    java.io.Writer.class).invoke(loader, target, Integer.valueOf(0),
                    Boolean.TRUE, out);
            } finally {
                out.close();
            }
        } catch (ClassNotFoundException e) {
            try {
                PrintWriter out = new PrintWriter(new FileWriter(outPath), true);
                out.println("nodisasm (host)");
                out.close();
            } catch (Exception x) {
                throw new RuntimeException(x);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
    /**
     * Direct (non-reflective) static call into L2-compiled Probes, to isolate
     * reflection machinery from codegen. Only dstoreVar_d for now.
     */
    static void direct(String methodName, String outPath) throws Exception {
        PrintWriter out = new PrintWriter(new FileWriter(outPath), true);
        try {
            out.println("direct|" + methodName);
            if (methodName.equals("dstoreVar_d")) {
                double r = Probes.dstoreVar_d(new double[]{0.0, 0.0, 0.0}, 1, 1.5);
                out.println("result|D:" + Long.toHexString(Double.doubleToLongBits(r)));
            } else {
                out.println("result|unknown-method");
            }
            out.println("done");
        } finally {
            out.close();
        }
    }

    /**
     * Nested helper types whose methods must also run L2 (virtual/interface
     * callees). A whole-class force can't cover them (separate VmTypes) and
     * can't exclude table methods, so forcing is per-item: CASES methods by
     * name plus these classes wholesale. FALLBACK methods are never forced.
     */
    static final String[] FORCE_NESTED = {
        "Probes$VBase", "Probes$VSub", "Probes$VFin", "Probes$IAdd",
    };

    static int forceOne(Object type, Method cr1, String name) throws Exception {
        Object r = cr1.invoke(type, name, Integer.valueOf(0), Boolean.TRUE);
        return ((Integer) r).intValue();
    }

    // ANCHOR-L2-233 (D3): batch runs the whole case set this many times;
    // repeats 2..K are written as repeat|i|<row> and the scoreboard requires
    // them byte-identical to pass 1 (re-seeding sensitivity).
    static final int REPEAT_K = 3;

    /**
     * Probes that run in pass 1 only. Measured 2026-10-06 on the first
     * repeat run: staticsOwn_i/staticsNested_i/staticsArray_i/staticsMixed_j
     * are accumulators by design (counter += bump, nestedInt += bump,
     * nestedArray[0] += i, nestedLong += i), and nestedClinit_i|0 must
     * observe an untouched world, so their values CANNOT reproduce on a
     * second pass -- every mismatch was in exactly these five names. Their
     * guard stays the single-pass host diff. A future probe that reddens
     * repeatcheck belongs here only after its semantics are read.
     */
    static final String[] REPEAT_SKIP = {
        "staticsOwn_i", "staticsNested_i", "staticsArray_i",
        "staticsMixed_j", "nestedClinit_i",
    };

    /**
     * ANCHOR-L2-233 (D3): per-method forcedness proof. `proof` collects
     * caseset| (distinct CASES names, from the table itself), nestedset|,
     * forceone|name|n and forcetype|class|n rows, emitted after the force|
     * header so head -n 1 stays the count line. A silent per-method compile
     * failure used to be invisible: unforced methods still produce correct
     * Java values, so the grid could pass while measuring nothing. The
     * scoreboard now requires every caseset name to carry forceone with n>=1.
     */
    static int forceL2(boolean want, String onlyMethod, java.util.List<String> proof) {
        if (!want) {
            return -1;
        }
        try {
            Class<?> vmType = Class.forName("org.jnode.vm.classmgr.VmType");
            Method fromClass = vmType.getMethod("fromClass", Class.class);
            Object type = fromClass.invoke(null, Probes.class);
            if (onlyMethod != null) {
                Method cr1 = vmType.getMethod("compileRuntime", String.class, int.class, boolean.class);
                Object n = cr1.invoke(type, onlyMethod, Integer.valueOf(0), Boolean.TRUE);
                int ni = ((Integer) n).intValue();
                proof.add("caseset|" + onlyMethod);
                proof.add("forceone|" + onlyMethod + "|" + ni);
                return ni;
            }
            // Per-item forcing: every CASES method plus the nested callee
            // classes. Whole-class forcing can't exclude FALLBACK methods
            // (their tables don't link) and never covered nested callees.
            Method cr1 = vmType.getMethod("compileRuntime", String.class,
                int.class, boolean.class);
            Method cr = vmType.getMethod("compileRuntime", int.class, boolean.class);
            int total = 0;
            java.util.HashSet done = new java.util.HashSet();
            // caseset from the table, a separate pass from the force loop
            // below, so a skipped iteration shows up as MISSING in the
            // scoreboard instead of vanishing with its own header.
            StringBuffer set = new StringBuffer();
            java.util.HashSet seen = new java.util.HashSet();
            for (int c = 0; c < CASES.length; c++) {
                String name = CASES[c][0];
                if (seen.add(name)) {
                    if (set.length() > 0) {
                        set.append(',');
                    }
                    set.append(name);
                }
            }
            proof.add("caseset|" + set);
            StringBuffer nested = new StringBuffer();
            for (int k = 0; k < FORCE_NESTED.length; k++) {
                if (nested.length() > 0) {
                    nested.append(',');
                }
                nested.append(FORCE_NESTED[k]);
            }
            proof.add("nestedset|" + nested);
            for (int c = 0; c < CASES.length; c++) {
                String name = CASES[c][0];
                if (done.add(name)) {
                    int n = forceOne(type, cr1, name);
                    total += n;
                    proof.add("forceone|" + name + "|" + n);
                }
            }
            for (int k = 0; k < FORCE_NESTED.length; k++) {
                Object ntype = fromClass.invoke(null, Class.forName(FORCE_NESTED[k]));
                Object n = cr.invoke(ntype, Integer.valueOf(0), Boolean.TRUE);
                int ni = ((Integer) n).intValue();
                total += ni;
                proof.add("forcetype|" + FORCE_NESTED[k] + "|" + ni);
            }
            return total;
        } catch (ClassNotFoundException e) {
            return -1; // host JDK: reference mode
        } catch (Throwable t) {
            return -2; // forcing failed loudly, never silently
        }
    }

    /**
     * Force each Probes method individually, reporting per-method status.
     * Isolates batch-context failures (a whole-class force aborts on the
     * first bad method without naming it). Host-safe: prints -1 per row.
     */
    static void forceAll(String outPath) throws Exception {
        PrintWriter out = new PrintWriter(new FileWriter(outPath), true);
        try {
            Method[] ms = Probes.class.getDeclaredMethods();
            for (int i = 0; i < ms.length; i++) {
                String name = ms[i].getName();
                int n;
                try {
                    Class<?> vmType = Class.forName("org.jnode.vm.classmgr.VmType");
                    Method fromClass = vmType.getMethod("fromClass", Class.class);
                    Object type = fromClass.invoke(null, Probes.class);
                    Method cr1 = vmType.getMethod("compileRuntime", String.class,
                        int.class, boolean.class);
                    Object r = cr1.invoke(type, name, Integer.valueOf(0), Boolean.TRUE);
                    n = ((Integer) r).intValue();
                } catch (ClassNotFoundException e) {
                    n = -1;
                } catch (Throwable t) {
                    n = -2;
                }
                out.println("forceone|" + name + "|" + n);
            }
            out.println("done");
        } finally {
            out.close();
        }
    }

    static Object decode(Class<?> t, String s) {
        if (t == Integer.TYPE) {
            try {
                return Integer.valueOf(Integer.decode(s).intValue());
            } catch (NumberFormatException e) {
                // ANCHOR-L2-232: hex forms above 0x7fffffff (0xF0F0F0F0) are
                // legal int bit patterns but Integer.decode rejects them as
                // overflow -- which silently turned the wand/wor rows into
                // DRIVER-EX on both sides, so those probes never executed.
                long lv = Long.decode(s).longValue();
                if (lv < Integer.MIN_VALUE || lv > 0xffffffffL) {
                    throw e;
                }
                return Integer.valueOf((int) lv);
            }
        } else if (t == Long.TYPE) {
            return Long.valueOf(Long.decode(s).longValue());
        } else if (t == Float.TYPE) {
            return Float.valueOf(Float.parseFloat(s));
        } else if (t == Double.TYPE) {
            return Double.valueOf(Double.parseDouble(s));
        } else if (t == Byte.TYPE) {
            int v = Integer.decode(s).intValue();
            if (v < -128 || v > 127) {
                throw new IllegalArgumentException("byte out of range " + s);
            }
            return Byte.valueOf((byte) v);
        } else if (t == Short.TYPE) {
            int v = Integer.decode(s).intValue();
            if (v < -32768 || v > 32767) {
                throw new IllegalArgumentException("short out of range " + s);
            }
            return Short.valueOf((short) v);
        } else if (t == Character.TYPE) {
            int v = Integer.decode(s).intValue();
            if (v < 0 || v > 65535) {
                throw new IllegalArgumentException("char out of range " + s);
            }
            return Character.valueOf((char) v);
        } else if (t == double[].class) {
            if (s.length() == 0) {
                return new double[0];
            }
            String[] parts = s.split(",");
            double[] a = new double[parts.length];
            for (int i = 0; i < parts.length; i++) {
                a[i] = Double.parseDouble(parts[i]);
            }
            return a;
        } else if (t == int[].class) {
            if (s.length() == 0) {
                return new int[0];
            }
            String[] parts = s.split(",");
            int[] a = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                a[i] = Integer.decode(parts[i]).intValue();
            }
            return a;
        }
        throw new IllegalArgumentException("bad param type " + t);
    }

    static String encodeArg(Object v) {
        if (v instanceof int[]) {
            int[] a = (int[]) v;
            StringBuffer sb = new StringBuffer();
            for (int i = 0; i < a.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(a[i]);
            }
            return sb.toString();
        }
        return String.valueOf(v);
    }

    static String encodeResult(Class<?> t, Object v) {
        if (t == Integer.TYPE) {
            return "I:" + Integer.toHexString(((Integer) v).intValue());
        } else if (t == Long.TYPE) {
            return "J:" + Long.toHexString(((Long) v).longValue());
        } else if (t == Float.TYPE) {
            return "F:" + Integer.toHexString(Float.floatToIntBits(((Float) v).floatValue()));
        } else if (t == Double.TYPE) {
            return "D:" + Long.toHexString(Double.doubleToLongBits(((Double) v).doubleValue()));
        }
        throw new IllegalArgumentException("bad return type " + t);
    }

    static boolean isRepeatSkipped(String name) {
        for (int i = 0; i < REPEAT_SKIP.length; i++) {
            if (REPEAT_SKIP[i].equals(name)) {
                return true;
            }
        }
        return false;
    }

    static String flat(String[] a, int from) {
        StringBuffer sb = new StringBuffer();
        for (int i = from; i < a.length; i++) {
            if (i > from) {
                sb.append(',');
            }
            sb.append(a[i]);
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        String outPath = (args.length > 0) ? args[0] : "out.txt";
        boolean wantForce = true;
        String onlyMethod = null;
        boolean forceOnly = false;
        boolean aotMode = false;
        // Usage: java OracleDriver <out.txt> [noforce|aot|one <method>|forceonly <method>|disasm <method>|forceall]
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("noforce")) {
                wantForce = false;
            } else if (args[i].equals("aot")) {
                // F4 (ANCHOR-L2-234): read values back from the code the
                // image already carries -- never force-compile anything.
                // Distinguished from noforce by the mode|aot label only,
                // so the scoreboard can require force|-1 for this leg.
                wantForce = false;
                aotMode = true;
            } else if (args[i].equals("one") && i + 1 < args.length) {
                onlyMethod = args[++i];
            } else if (args[i].equals("forceonly") && i + 1 < args.length) {
                onlyMethod = args[++i];
                wantForce = true;
                forceOnly = true;
            } else if (args[i].equals("disasm") && i + 1 < args.length) {
                disasm(args[++i], outPath);
                return;
            } else if (args[i].equals("forceall")) {
                forceAll(outPath);
                return;
            } else if (args[i].equals("direct") && i + 1 < args.length) {
                direct(args[++i], outPath);
                return;
            }
        }
        PrintWriter out = new PrintWriter(new FileWriter(outPath), true);
        try {
            java.util.List<String> proof = new java.util.ArrayList<String>();
            int forced = forceL2(wantForce, onlyMethod, proof);
            out.println("force|" + forced + (onlyMethod == null ? "" : "|" + onlyMethod));
            // ANCHOR-L2-233: the file self-describes its mode, so the
            // scoreboard knows which strict checks a batch run owes.
            // ANCHOR-L2-234 (F4): `aot` is noforce with its own label --
            // never force, so the values flow through whatever code the
            // image already carries (the whole point of the aotoracle leg).
            out.println("mode|"
                + (forceOnly ? "forceonly"
                    : (onlyMethod != null ? "one"
                        : (wantForce ? "batch"
                            : (aotMode ? "aot" : "noforce")))));
            for (int i = 0; i < proof.size(); i++) {
                out.println((String) proof.get(i));
            }
            out.flush();
            if (forceOnly) {
                out.println("done");
                return;
            }
            // Bisect markers (one-mode only; keep batch output diff-clean).
            final boolean mark = (onlyMethod != null);
            Method[] ms = Probes.class.getDeclaredMethods();
            String[][][] sections = new String[][][]{CASES, FALLBACK_CASES};
            // ANCHOR-L2-233: batch re-runs the whole case set REPEAT_K times;
            // pass 1 writes plain rows (the host diff), passes 2..K write
            // repeat|i|<row> for the scoreboard re-seed check. Forced only:
            // the host reference stays a single-pass file.
            final int passes = (wantForce && onlyMethod == null) ? REPEAT_K : 1;
            for (int pass = 0; pass < passes; pass++) {
            final String tag = (pass == 0) ? "" : ("repeat|" + (pass + 1) + "|");
            for (int s = 0; s < sections.length; s++) {
            for (int c = 0; c < sections[s].length; c++) {
                String[] cs = sections[s][c];
                String name = cs[0];
                if (onlyMethod != null && !onlyMethod.equals(name)) {
                    continue;
                }
                if (pass > 0 && isRepeatSkipped(name)) {
                    continue;
                }
                String line;
                try {
                    Method m = null;
                    for (int i = 0; i < ms.length; i++) {
                        if (ms[i].getName().equals(name)
                            && ms[i].getParameterTypes().length == cs.length - 1) {
                            m = ms[i];
                            break;
                        }
                    }
                    if (m == null) {
                        throw new NoSuchMethodException(name);
                    }
                    Class<?>[] pt = m.getParameterTypes();
                    Object[] av = new Object[pt.length];
                    for (int i = 0; i < pt.length; i++) {
                        av[i] = decode(pt[i], cs[i + 1]);
                    }
                    if (mark) {
                        out.println("mark|before-invoke|" + name);
                    }
                    Object r = m.invoke(null, av);
                    if (mark) {
                        out.println("mark|after-invoke|" + name);
                    }
                    line = name + "|" + flat(cs, 1) + "|"
                        + encodeResult(m.getReturnType(), r);
                } catch (InvocationTargetException e) {
                    Throwable t = e.getTargetException();
                    String msg = (t.getMessage() == null) ? "" : t.getMessage();
                    msg = msg.replace('\n', ' ').replace('\r', ' ').replace('|', ' ');
                    if (msg.length() > 60) {
                        msg = msg.substring(0, 60);
                    }
                    line = name + "|" + flat(cs, 1) + "|EX:" + t.getClass().getName()
                        + ":" + msg;
                } catch (Throwable t) {
                    line = name + "|" + flat(cs, 1) + "|DRIVER-EX:" + t;
                }
                out.println(tag + line);
            }
            }
            }
            out.println("done");
        } finally {
            out.close();
        }
    }
}
