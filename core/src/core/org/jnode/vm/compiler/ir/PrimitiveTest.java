/*
 * $Id$
 *
 * Copyright (C) 2003-2014 JNode.org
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
 
package org.jnode.vm.compiler.ir;

/**
 * @author Levente S\u00e1ntha
 */
public class PrimitiveTest {

    /**
     * ****** INT ******************************
     */

    public static int appel() {
        int i, j, k;
        i = 1;
        j = 1;
        k = 0;
        while (k < 100) {
            if (j < 20) {
                j = i;
                k = k + 1;
            } else {
                j = k;
                k = k + 2;
            }
        }
        return j;
    }

    public static int trivial1(int a) {
        int ret = 0;
        if (a > ret) {
            ret = a;
        }
        return ret;
    }

    public static int trivial1_(int a) {
        int b = 1 + a;
        int c = b + 1;
        return a;
    }

    public static int trivial2() {
        return 1 == 1 ? 3 : 7;
    }

    public static int trivial1_() {
        int a = 0;
        while (a < 10) a++;
        return a;
    }

    public static void main(String[] argv) {
        //System.out.println(trivial1());
    }

    public static int arithOptLoop(int a0, int a1, int a2) {
        int l3 = 1;
        int l4 = 3 * a1;
        for (int l5 = 10; l5 > 0; l5 -= 1) {
            l3 += 2 * a0 + l4;
            l4 += 1;
        }
        return l3;
    }

    public static int arithOptIntx(int a0, int a1, int a2) {
        return a0 + a1;
    }

    public static int discriminant(int a0, int a1, int a2) {
        return a1 * a1 - 4 * a0 * a2;
    }

    public static int simple(int a0, int a1) {
        int l0 = a1;
        return -l0;
    }

    public static int const0(int a0, int a1) {
        int l0 = 0;
        if (a0 == 0) {
            l0 = -1;
        }
        if (a0 > 0) {
            l0 = 1;
        }
        return l0;
    }

    public static int ifElse(int a0) {
        int l0;
        if (a0 == 0) {
            l0 = 1;
        } else {
            l0 = -1;
        }
        return l0;
    }

    public static int simpleWhile(int a0) {
        int l0 = 1;
        while (l0 < 10) {
            l0 += 1;
        }
        return l0;
    }

    public static int const12(int a0, int a1) {
        int l0 = 10, l1 = 0;
        while (l0 > 0) {
            l1 = a1 * l1 + a0;
            l0 = l0 - 1;
        }
        return l1;
    }

    //compile it with no optimisation (see kjc -O0 - the kopi compiler)
    public static int unconditionalJump(int a0, int a1) {
        int l0 = 1;
        for (;;) {
            l0 = a0 + a1 + l0;
            for (;;) {
                l0 = a0 + a1 + l0;
                for (;;) {
                    l0 = a0 + a1 + l0;
                    break;
                }
                break;
            }
            break;
        }
        return l0;
    }

    public static int const6(int a0, int a1) {
        int l1 = a1 | a0;
        int l2 = a0 & a1;
        return l1 ^ l1 + l2 ^ l2 - 2 * l1 * l2;
    }

    void const5() {
        int l1 = 0, l2 = 1, l3 = 3;
        l3 = l1 + l2;
    }

    public static int const4(int a0, int a1) {
        int l1 = a1 + a0;
        int l2 = a0 * a1;
        return l1 * l1 + l2 * l2 + 2 * l1 * l2;
    }

    public static int const3(int a0, int a1) {
        //int l1 = -134;
        //int l2 = 2;
        //int l3 = 3;
        //return (int)(1 + 2 * 3.5 + 1) % 6  ;
        //return  - ((l1 + l2 + l3 + l1* l2* l3) / l2);
        return a1 + a1 + a0;
    }

    public static int const2(int a0, int a1) {
        //int l1 = -134;
        //int l2 = 2;
        //int l3 = 3;
        //return (int)(1 + 2 * 3.5 + 1) % 6  ;
        //return  - ((l1 + l2 + l3 + l1* l2* l3) / l2);
        return (byte) 2 + a1;
    }

    public static int erro1(int a0, int a1) {
        return a0 < a1 ? a0 : a1;
    }

    public static int ifTest(int a0, int a1) {
        int l0;
        if (a0 > a1)
            l0 = a0;
        else
            l0 = a1;
        return l0;
    }

    public static int const13(int a0, int a1) {
        int l0 = 1;
        for (;;) {
            //l0 = a0 + a1 + l0;
            if (l0 > 0)
                break;
            l0++;
        }
        return a0;
    }

    public static int const1(int a0, int a1) {
        int i0 = a0;
        while (i0 > 0) {
            i0 = i0 - 1;
            a1 = a1 + 1;
        }
        return a1;
    }

    public static int const10(int a0, int a1) {
        //while(a0-- >0) a1++;
        return a1 + 1 + a0 * (1 + 3 * a1 + 2 * a0);
    }

    public static int terniary1(int a0, int a1) {
        return 1;
    }

    public static int terniary2(int a0, int a1) {
        return a0 < 0 ? a0 : a1;
    }

    public static int terniary3(int a0, int a1) {
        int l0 = a0 + a0;
        int l1 = a1 * a1;
        return l0 < l1 ? a0 : a1;
    }


    public static int const9(int a0, int a1) {
        int l1 = a1 + a0;
        int l2 = a0 * a1;
        return l1 * l1 + l2 * l2 + 2 * l1 * l2;
    }

    public static int terniary0(int a0, int a1) {
        int l1 = 2;
        int l2 = 3;
        int l3 = 4;
        int l4 = l1 + a0;
        int l5 = l4 + l2 + a0;
        int l6 = l5 + l3;
        int l7 = a0 + a1;
        int l8 = a0 * a1;
        int l9 = a0 * a1 + a0;
        int l10 = a0 * a1 + a1;
        return 1111117 * a0 + a1 * l6 + l7 + l8 + l9 + l10;
    }

    public static int terniary10(int a0, int a1) {
        int l0 = a0 + a1;
        int l1 = a1 - a0 - 1;
        return l0 % l1;
    }

    public static int terniary11(int a0, int a1) {
        return a0 << a1;
    }

    public static int terniary12(int a0, int a1) {
        short s = (short) (2 * a0);
        byte b = (byte) (a1 * 2);
        char c = (char) (a1 + a0);
        int l1 = a0 + s;
        int l2 = a1 + b;
        return l1 + l2 + c;
    }

    public static int terniary13(int a0, int a1) {
        byte b = (byte) (a1 + 1);
        return b;
    }

//  todo
//  public static float terniary14(float a0, float a1) {
//        return 1 + a0 + a1;
//    }

    public static int terniary14(int a0, int a1) {
        return 1 + a0 + a1;
    }

    public static int terniary15(int a0, int a1) {
        return a0 * a1 + a0 * a1;
    }

    //error
    public static int terniary16(int a0, int a1) {
        int s = 0;
        for (int i = 0; i < 10000; i++)
            s = a0 * s + a1 * s + i + 1;
        return s;
    }

    public static int terniary18(int a0, int a1) {
        return (a0 / a1 + a1 / a0 + (a0 - a1) / (a0 + a1) + (a0 + a1) / (a0 * a1)) / (a0 * a1 / (a0 + a1) + 1);
    }

    public static int terniary17(int a0, int a1) {
        return (a0 * a0 + a1 * a1 + a1 * a0) / ((a0 + a1) + (a0 + a1) / (a0 + a0));
    }

    public static int terniary20(int a0, int a1) {
        int l0 = a0 / a1;
        int l1 = (a0 + a1) / 2;
        int l2 = (a0 * a1) / (a0 + a1);
        int l3 = (l0 + l1 + l2) / (a0 + a1);
        return ((1 + l0) / (1 + l1) + (2 + l0) / (1 + l2) + (3 + l0) / (1 + l3) + (4 + l1) / (1 + l2) +
            (5 + l2) / (1 + l3)) / (a0 - a1);
    }

    public static int terniary19(int a0, int a1) {
        int l1 = a0;
        int l3 = a0 + a0;
        return 1 / (1 + a0) + (1 + l1) / (1 + l1) + (1 + l1) / (1 + l3);
    }

    public static int terniary21(int a0, int a1) {
        return (1 * a0) / (1 * a0) + (1 * a0) / (1 * a0) + (1 * a0) / (1 * a0); // + (1 * a0)/(1 * a0) +
        //(1 * a0)/(1 * a0 );
    }

    //failure
    public static int terniary22(int a0, int a1) {
        int l0 = a0 + a1;
        int l1 = a0 + a1;
        int l2 = a0 + a1;
        int l3 = a0 + a1;
        int l4 = a0 + a1;
        int l5 = a0 + a1;
        int l6 = a0 + a1;
        int l7 = a0 + a1;
        int l8 = a0 + a1;
        //int l9 = a0 + a1;
        return l0 + l1 + l2 + l3 + l4 + l5 + l6 + l7 + l8; // + l9;
    }

    public static int terniary23(int a0, int a1) {
        return ((((((a0 * a1 + a1) << a1) / a0) >>> a0) + a0 * a1) >> (a1 - 2)) +
            (((17 * a0 * a1) << 3) % (a0 + a1 + 1));
    }

    public static float terniary24(float a0, float a1) {
        //  float l0 = a0 + a1;
        //    float l1 = a0 + a1;
        //      int l2 = (int)l0 + 2;
//        float l3 = l1 + (float)l2;
        return a0; //l3;
    }

    public static int terniary(int a0, int a1) {
        float f0 = a0; // + 1.3f;
        float f1 = a1; // + 1.7f;
//        float f2 = f0 / f1;
//        float f3 = f0 * f1;
        return (int) (f0 / f1);
    }

    public static int terniary25(int a0, int a1) {
        return a0 / a1;
    }

//    //todo
//    public static long laddl(long a0, long a1) {
//        long l = a0;
//        return l + a1;
//    }


    public static long ladd(long a0, long a1) {
        return a0 + a1;
    }

    public static long lsub(long a0, long a1) {
        return a0 - a1;
    }

    public static long lmul(long a0, long a1) {
        return a0 * a1;
    }

    public static long ldiv(long a0, long a1) {
        return a0 / a1;
    }

    public static long lrem(long a0, long a1) {
        return a0 % a1;
    }

    public static long land(long a0, long a1) {
        return a0 & a1;
    }

    public static long lor(long a0, long a1) {
        return a0 | a1;
    }

    public static long lxor(long a0, long a1) {
        return a0 ^ a1;
    }

    public static int add(int a0, int a1) {
        return a0 + a1;
    }

    public static int sub(int a0, int a1) {
        return a0 - a1;
    }

    public static int mul(int a0, int a1) {
        return a0 * a1;
    }

    public static int div(int a0, int a1) {
        return a0 / a1;
    }

    public static int and(int a0, int a1) {
        return a0 & a1;
    }

    public static int or(int a0, int a1) {
        return a0 | a1;
    }

    public static int xor(int a0, int a1) {
        return a0 ^ a1;
    }


    //misc
    public static int test1() {
        return 1;
    }

    public int test2() {
        return 1;
    }

    public static int sum1(int a) {
        int sum =  0;
        for (int i = 1; i <= a; i++) {
            sum += i;
        }
        return sum;
    }

    public int sum2(int a) {
        int sum =  0;
        for (int i = 1; i <= a; i++) {
            sum += i;
        }
        return sum;
    }

    // CG-4a switch corpus (ANCHOR-L2-070)
    public static int switchDense(int a0) {
        switch (a0) {
            case 0: return 10;
            case 1: return 11;
            case 2: return 12;
            case 3: return 13;
            case 4: return 14;
            case 5: return 15;
            default: return -1;
        }
    }

    public static int switchSparse(int a0) {
        switch (a0) {
            case -100: return 1;
            case 7: return 2;
            case 1000: return 3;
            default: return -1;
        }
    }

    public static int switchSmall(int a0) {
        switch (a0) {
            case 0: return 100;
            case 1: return 200;
            case 2: return 300;
            default: return -1;
        }
    }

    // CG-4b array corpus (ANCHOR-L2-071; 4-byte element types only)
    public static int[] newIntArray(int n) {
        return new int[n];
    }

    public static int arraySum(int[] a) {
        int s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    public static void arrayFill(int[] a, int v) {
        for (int i = 0; i < a.length; i++) {
            a[i] = v;
        }
    }

    public static int arrayLength(int[] a) {
        return a.length;
    }

    public static float floatArraySum(float[] a) {
        float s = 0.0f;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    public static int objArrayNull(Object[] a) {
        return (a[0] == null) ? 1 : 0;
    }

    public static double dret(double a0) {
        return a0 + 1.0;
    }

    // CG-4c type corpus (ANCHOR-L2-074; `new` needs invokespecial, CG-4e)
    public static int isString(Object o) {
        return (o instanceof String) ? 1 : 0;
    }

    public static int isSerializable(Object o) {
        return (o instanceof java.io.Serializable) ? 1 : 0;
    }

    public static int isIntArray(Object o) {
        return (o instanceof int[]) ? 1 : 0;
    }

    public static String castString(Object o) {
        return (String) o;
    }

    public static java.io.Serializable castSer(Object o) {
        return (java.io.Serializable) o;
    }

    public static String hello() {
        return "hi";
    }

    public static Class stringClass() {
        return String.class;
    }

    public static int[][] multi(int n) {
        return new int[n][2];
    }

    // CG-4d field corpus (ANCHOR-L2-075)
    static int sInt;
    static long sLong;
    static Object sObj;
    static int sInit = 42;
    int iInt;
    long iLong;
    float iFloat;
    Object iObj;

    public static int getSInt() {
        return sInt;
    }

    public static void setSInt(int v) {
        sInt = v;
    }

    public static long getSLong() {
        return sLong;
    }

    public static void setSLong(long v) {
        sLong = v;
    }

    public static Object getSObj() {
        return sObj;
    }

    public static void setSObj(Object v) {
        sObj = v;
    }

    public static int getSInit() {
        return sInit;
    }

    public static int getIInt(PrimitiveTest t) {
        return t.iInt;
    }

    public static void setIInt(PrimitiveTest t, int v) {
        t.iInt = v;
    }

    public static long getILong(PrimitiveTest t) {
        return t.iLong;
    }

    public static void setILong(PrimitiveTest t, long v) {
        t.iLong = v;
    }

    public static float getIFloat(PrimitiveTest t) {
        return t.iFloat;
    }

    public static void setIFloat(PrimitiveTest t, float v) {
        t.iFloat = v;
    }

    public static Object getIObj(PrimitiveTest t) {
        return t.iObj;
    }

    // CG-4e call corpus (ANCHOR-L2-076)
    public static int idStatic(int x) {
        return x * 2;
    }

    public static int callStatic(int x) {
        return idStatic(x) + 1;
    }

    public int idVirt(int x) {
        return x + 10;
    }

    public final int idFinal(int x) {
        return x + 20;
    }

    private int idPriv(int x) {
        return x + 30;
    }

    public static int callVirt(PrimitiveTest t, int x) {
        return t.idVirt(x);
    }

    public static int callFinal(PrimitiveTest t, int x) {
        return t.idFinal(x);
    }

    public static int callPriv(PrimitiveTest t, int x) {
        return t.idPriv(x);
    }

    public static String strOf(java.io.Serializable s) {
        return s.toString();
    }

    public static long idLong(long x) {
        return x + 1L;
    }

    public static long callLong(long x) {
        return idLong(x) + 2L;
    }

    public static double idDouble(double x) {
        return x * 2.0;
    }

    public static double callDouble(double x) {
        return idDouble(x) + 0.5;
    }

    public static int makeAndGet(int v) {
        PrimitiveTest t = new PrimitiveTest();
        t.iInt = v;
        return t.iInt;
    }

    // CG-4f corpus (ANCHOR-L2-077)
    public static int tryCatch(int x) {
        try {
            return 10 / x;
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    public static int throwIt(int x) {
        if (x < 0) {
            throw new IllegalArgumentException();
        }
        return x;
    }

    public static synchronized int syncMethod(int x) {
        return x + 1;
    }

    public static int syncBlock(Object lock, int x) {
        synchronized (lock) {
            return x + 2;
        }
    }

    public static int dupExpr(PrimitiveTest t, int v) {
        return t.iInt = v;
    }

    public static void discard(int x) {
        idStatic(x);
    }

    public static String concat(int x) {
        return "v=" + x;
    }

    // dup shape probes (ANCHOR-L2-078; shapes verified with javap below)
    public static long dupArrAssign(long[] a, int i, long v) {
        return a[i] = v;
    }

    public static long dupArrUse(long[] a, int i) {
        return a[i] = a[i];
    }

    // ANCHOR-L2-197: chained long-field assignment. javac emits two dup2_x1
    // over a single object ref -- the exact shape of
    // VirtualDirEntry#<init> (verified with javap). The second dup2_x1 only
    // matches a legal layout if the first one typed all five of its
    // destination slots, because fixType() never overwrites a slot type.
    long stampCreated;
    long stampModified;
    long stampAccessed;

    public static void dup2x1Stamp(PrimitiveTest t) {
        t.stampCreated = t.stampModified = t.stampAccessed = System.currentTimeMillis();
    }

    // Extra array widths (ANCHOR-L2-078)
    public static long larraySum(long[] a) {
        long s = 0L;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    public static void larrayFill(long[] a, long v) {
        for (int i = 0; i < a.length; i++) {
            a[i] = v;
        }
    }

    public static double darraySum(double[] a) {
        double s = 0.0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    public static int barraySum(byte[] a) {
        int s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    public static void barrayFill(byte[] a, byte v) {
        for (int i = 0; i < a.length; i++) {
            a[i] = v;
        }
    }

    public static int carrayGet(char[] a, int i) {
        return a[i];
    }

    public static void sarraySet(short[] a, int i, short v) {
        a[i] = v;
    }

    public static int sarrayGet(short[] a, int i) {
        return a[i];
    }

    public static void darrayFill(double[] a, double v) {
        for (int i = 0; i < a.length; i++) {
            a[i] = v;
        }
    }

    /**
     * ANCHOR-L2-081: folded wide-constant stores (javac emits the constant
     * inline, so the store rhs is CONSTANT, never a spilled variable).
     */
    public static void larrayConstStore(long[] a, int i) {
        a[i] = 0x123456789ABCDEF0L;
    }

    public static void darrayConstStore(double[] a, int i) {
        a[i] = 1.5;
    }

    public static void carraySet(char[] a, int i, char v) {
        a[i] = v;
    }

    /**
     * 107 corpus: the lock is live across runtime calls (enter, init,
     * exit) and into the handler; it must take a stack home.
     */
    public static int syncThrow(int x) {
        Object o = new Object();
        try {
            synchronized (o) {
                if (x == 0) {
                    throw new IllegalArgumentException();
                }
                return x;
            }
        } catch (IllegalArgumentException e) {
            return -7;
        }
    }

    /**
     * 107 corpus: array + handler; the array ref is live across the
     * (conditional) bounds-failure call into the handler.
     */
    public static int arrayCatch(int[] a, int i) {
        try {
            return a[i];
        } catch (ArrayIndexOutOfBoundsException e) {
            return -999;
        }
    }

    /**
     * 108 corpus: instanceof reads its ref and writes its result in one
     * emission; the homes must differ when the ranges touch.
     */
    public static int instOf(Object o) {
        if (o instanceof String) {
            return 1;
        }
        return 0;
    }

    static int riskyParse() {
        return Integer.parseInt("x");
    }

    /**
     * ANCHOR-L2-129 corpus: sibling-handler SSA leak probe. The try region
     * stores r after the throwing call; catch1 defines r; catch2 reads r.
     * catch2's add must bind the PRE-try version (r = 1, def in the entry
     * block), never catch1's version. (Runtime note: parseInt throws
     * NumberFormatException, so catch1 always wins dynamically and the
     * method returns 10; the bug is latent on the catch2 edge. Assert the
     * SSA binding, not the value.)
     */
    public static int twoCatches() {
        int r = 1;
        try {
            int q = riskyParse();
            r = 5;
        } catch (IllegalArgumentException e) {
            r = 10;
        } catch (RuntimeException e2) {
            r = r + 100;
        }
        return r;
    }

    // ---------------- ANCHOR-L2-137 synthetic complex-shape probes ----------------
    // These exercise the exception-flow, switch and loop machinery the L2
    // backend's SSA/deSSA has only approximated. Each is loadable by the host
    // verifier harness (runToPostDce) so a structural defect surfaces here
    // rather than at a guest-VM panic.

    /**
     * Loop-carried long accumulator behind a try/finally. The long value
     * crosses the finally boundary, so its phi sources include a version
     * defined after the try block -- the shape that exposed the
     * REFERENCE-typed-long copy (L2-137).
     */
    public static long loopLongTryFinally(int n) {
        long acc = 0L;
        int i = 0;
        while (i < n) {
            try {
                acc += (long) i;
                if (i == 3) {
                    throw new RuntimeException("boom");
                }
            } finally {
                i++;
            }
        }
        return acc;
    }

    /**
     * Nested handlers with a long local: outer catch re-reads the long after
     * the inner catch modified it. Sibling-handler read must bind the pre-try
     * version (ANCHOR-L2-129), and both halves must survive.
     */
    public static long nestedCatchLong(int n) {
        long acc = 0L;
        try {
            try {
                acc = acc + (long) n;
                if (n < 0) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException e) {
                acc = acc - 1L;
            }
            acc = acc + 100L;
        } catch (RuntimeException e2) {
            acc = acc - 1000L;
        }
        return acc;
    }

    /**
     * Table switch with a long accumulator and a loop. Switch targets merge
     * through phis; the long must keep both halves.
     */
    public static long switchLongLoop(int n) {
        long acc = 0L;
        for (int i = 0; i < n; i++) {
            switch (i % 4) {
                case 0: acc += 1L; break;
                case 1: acc += 10L; break;
                case 2: acc += 100L; break;
                default: acc += 1000L; break;
            }
        }
        return acc;
    }

    /**
     * Lookup switch feeding a long phi inside a try/catch. The exception
     * handler re-reads the long; the phi source on the exceptional edge is
     * the pre-try value (S6.4 approximation).
     */
    public static long lookupLongTry(int n) {
        long acc = 0L;
        try {
            switch (n) {
                case -1: acc = 1L; throw new IllegalStateException();
                case 0: acc = 2L; break;
                case 1: acc = 4L; break;
                case 2: acc = 8L; break;
                default: acc = 16L; break;
            }
        } catch (IllegalStateException e) {
            acc = -1L;
        } catch (RuntimeException e2) {
            acc = -2L;
        }
        return acc;
    }

    /**
     * finally that throws, with a long accumulator updated in both the try
     * and the finally. The finally's throw must not lose the long's halves.
     */
    public static long finallyThrowsLong(int n) {
        long acc = 0L;
        try {
            // ANCHOR-L2-159: the try body THROWS for n == 0 (long divide),
            // so the finally is entered on the EXCEPTIONAL edge with acc
            // still at its pre-try value -- the Wave C regression shape
            // (handler-entry phi source + copy placement). The suite was
            // intermittently red here before the fix; with the throwing
            // body it is deterministically green.
            acc = acc + (long) n / (long) n;
        } finally {
            acc = acc + 1000L;
            if (n == 0) {
                throw new IllegalStateException("finally");
            }
        }
        return acc;
    }
    public static long loopSwitchLong(int n) {        long acc = 0L;
        int i = 0;
        outer:
        while (i < n) {
            switch (i & 3) {
                case 0:
                    acc += (long) i;
                    i++;
                    continue;
                case 1:
                    acc -= (long) i;
                    break;
                case 2:
                    acc *= 2L;
                    break;
                default:
                    break outer;
            }
            i++;
        }
        return acc;
    }

    /**
     * ANCHOR-L2-141: narrow array load whose temp the allocator homes in
     * ECX while ECX is live across the load (loop length). The emitter
     * preserves ECX with push/pop around its index temp; writing the result
     * into ECX pre-fix died at the POP (guest: sum 9 instead of 294).
     */
    public static int baloadEcxLoop() {
        byte[] b = new byte[3];
        b[0] = 97;
        b[1] = 98;
        b[2] = 99;
        int sum = 0;
        for (int i = 0; i < b.length; i++) {
            sum += b[i];
        }
        return sum;
    }

    /**
     * ANCHOR-L2-147: ldiv in try; the handler must see the pre-try
     * version. Pre-fix `isCallLike` missed LDIV/LREM, so the in-try def
     * was deemed always-executed and the handler read a never-written
     * home when the divide threw.
     */
    public static long divInTry(long a, long b) {
        long acc = 0;
        try {
            acc = acc + (a / b);
        } catch (ArithmeticException e) {
            return acc;
        }
        return acc + 100;
    }

    public static long divAfterAdd(long a, long n) {
        long acc = 0;
        try {
            acc = acc + n;
            acc = acc + (a / (n - n));
        } catch (ArithmeticException e) {
            return acc;
        }
        return -1;
    }

    /**
     * ANCHOR-L2-217 (G9/P19): ArrayLengthAssignQuad reads arr.length and
     * throws NPE before its own result exists, exactly as ArrayAssignQuad
     * does -- but P5 only added it to the DCE keep-list, never to
     * isCallLike. The def quad's address equals the address scanned by
     * isDefUnwrittenOnExceptionalEdge (q.getAddress() <= defAddr), so its
     * membership decides whether the handler is handed the pre-try version
     * of v or the in-try one the NPE path never produced.
     */
    public static int lenInTry(int[] arr) {
        int v = 0;
        try {
            v = arr.length;
        } catch (RuntimeException e) {
            return v;
        }
        return v + 1;
    }

    /**
     * ANCHOR-L2-216 (G8/P18): the in-try def sits AFTER a call in its own
     * block, so isDefUnwrittenOnExceptionalEdge calls it possibly-unwritten,
     * yet the exception is thrown from a LATER block that this def block
     * dominates -- control can only reach that block after the def ran. The
     * handler must see twice(a), not the pre-try 0. The branch between them
     * is what makes it an inter-block case rather than the intra-block one
     * ANCHOR-L2-139 already decides.
     */
    public static int interBlockDef(int[] arr, int a, int n) {
        int x = 0;
        try {
            x = twice(a);
            if (n > 0) {
                arr[n] = a;
            }
            return x;
        } catch (RuntimeException e) {
            return -x;
        }
    }

    /**
     * TEMP-P9 probe: always-executed in-try def + in-handler join.
     * The handler join must see the in-try version on the entry edge.
     */
    public static int handlerAlwaysExec(int[] arr, int n, int m) {
        int v = 0;
        try {
            v = n + 1;
            int t = arr[n];
            v = v + t;
        } catch (RuntimeException e) {
            if (m > 0) {
                v = v + 100;
            }
            return v;
        }
        return v;
    }

    /**
     * ANCHOR-L2-218 (G12/M5): a field is loaded into a local that is never
     * read. Zero use, so removeUnusedVars kills the def -- and with it the
     * NullPointerException the getfield would throw on a null receiver, or
     * the class initialization the getstatic performs. Same mechanism as
     * P5's deadThrowObserved (L2-146), one class over: a throwing DEF is
     * live for its effect whether the operation is a divide, an array
     * access or a field load. The fixtures are plain javac output -- the
     * dead store survives into the bytecode, so nothing here needs
     * hand-built bytecode.
     */
    public int instanceField;

    private static int staticField = 7;

    public static int deadGetField(PrimitiveTest p) {
        try {
            int t = p.instanceField;
        } catch (NullPointerException e) {
            return -1;
        }
        return 1;
    }

    public static int deadGetStatic() {
        try {
            int t = staticField;
        } catch (ExceptionInInitializerError e) {
            return -1;
        }
        return 1;
    }

    /**
     * ANCHOR-L2-219 (G12/M5): both constants below are REFERENCE-valued and
     * both quad constructors overwrote that on the SSA-visible lhs. The
     * index ctor CLONES the stack slot, so IRGenerator's own REFERENCE
     * stamp on the slot survives while the clone does not. Measured: the
     * class def cannot fold (a VmConstClass is not a Constant) and stays
     * live through the store; the null def folds into its consumer as a
     * constant 0 and dies. javac emits plain `ldc <class>; putstatic` /
     * `aconst_null; putstatic`, so nothing here needs hand-built bytecode.
     */
    public static int classConstTyped() {
        sObj = String.class;
        return 1;
    }

    public static int nullConstTyped() {
        sObj = null;
        return 1;
    }

    /**
     * ANCHOR-L2-219 (G12/M5), the merge shape: a phi needs variable
     * sources, so the constant cannot vanish into a consumer. Measured on
     * the pre-fix tree, the phi home and the phi-edge copies read
     * REFERENCE anyway -- their type comes from the SSA slot chain, not
     * from this quad's lhs -- so no live miscompile is claimed for either
     * constant half; the census lints stamp the defect corpus-wide.
     */
    public static int nullMergeTyped(boolean c, Object p) {
        Object o;
        if (c) {
            o = null;
        } else {
            o = p;
        }
        sObj = o;
        return 1;
    }

    /**
     * ANCHOR-L2-219 (G12/M5), the live half: a VmConstClass is not a
     * Constant, so this def cannot fold away the way aconst_null does (all
     * 1052 corpus null defs fold to IntConstant(0) and die) -- it stays a
     * live phi source, carrying its own stamp. Measured pre-fix the stamp
     * was INT at 231 live sites, while the phi home still read REFERENCE
     * because typePhiResults (IRControlFlowGraph:825) reads the phi-edge
     * copies and not this quad.
     */
    public static int classMergeTyped(boolean c, Object p) {
        Object o;
        if (c) {
            o = String.class;
        } else {
            o = p;
        }
        sObj = o;
        return 1;
    }

    /**
     * ANCHOR-L2-149: wide constant static store. Pre-fix the
     * `putstatic` wide-CONSTANT arm materialized both halves into
     * SR1/EDX and fell off the end without the store, leaving the
     * field at its zero default (guest: `static long X = 5L;` read 0).
     */
    private static long wideConstStatic = 5L;

    public static long getWideConstStatic() {
        return wideConstStatic;
    }

    /**
     * ANCHOR-L2-179 (NEW-3): 32-bit FLOAT constant static store. The
     * narrow `putstatic` arms tested only `instanceof IntConstant`, so the
     * `FloatConstant` from `ldc 2.1f` fell through to
     * `throw new IllegalArgumentException()` and the whole method failed to
     * compile -- census `java.awt.font.TextMeasurer#<clinit>` FAILED=1
     * (`ldc 2.1f; putstatic F; iconst_0; putstatic Z; return`).
     */
    private static float floatConstStatic = 2.1f;

    public static float getFloatConstStatic() {
        return floatConstStatic;
    }

    /**
     * ANCHOR-L2-186: a CONSTANT-null receiver with a CONSTANT value. javac
     * emits `aconst_null; checkcast; iconst_5; putfield`, which reaches the
     * constant-null arm of RefStoreQuad with a CONSTANT value operand. The
     * first L2-181 cut passed that value to writeMOV_Const where the OPERAND
     * SIZE belongs, so every one of these four shapes failed to compile
     * (`Invalid operand size 5` / `Invalid operand size 0` /
     * `ClassCastException LongConstant`) and emitted no code at all. The
     * guarded probe took an int parameter, so it exercised only the
     * REGISTER/STACK arms of that arm.
     */
    public static class NullHolder {
        public int f;
        public long g;
    }

    public static void nullPutIntConst() {
        ((NullHolder) null).f = 5;
    }

    public static void nullPutWideConst() {
        ((NullHolder) null).g = 7L;
    }

    /**
     * ANCHOR-L2-186: the wide half of the constant-null GETFIELD used to be
     * read AFTER SR1 had been overwritten with the low half, i.e. off the
     * value instead of off null (`mov eax,[eax+8]; mov ebx,[eax+12]`).
     */
    public static long nullGetWideConst() {
        return ((NullHolder) null).g;
    }

    /**
     * ANCHOR-L2-151: divide by a constant zero hidden behind a local.
     * Pre-fix copy propagation substituted the zero and the const/const
     * fold evaluated host division: L2 compilation died with
     * `ArithmeticException: / by zero at Constant.iDiv`. The JVM must
     * trap at RUN time instead.
     */
    /**
     * ANCHOR-L2-156: float/double -> int/long conversion semantics.
     * Pre-fix these four L2 sites emitted a bare FISTP under the global
     * round-to-nearest control word: (int) 3.7d gave 4, NaN gave
     * Integer.MIN_VALUE, and +-Inf gave the x87 indefinite value. The
     * JLS requires truncation toward zero, NaN -> 0 and saturation.
     */
    public static int d2iRounding(double d) {
        return (int) d;
    }

    public static int d2iNaN(double d) {
        return (int) d;
    }

    public static int d2iInf(double d) {
        return (int) d;
    }

    public static long f2lRounding(float f) {
        return (long) f;
    }

    public static long f2lNaN(float f) {
        return (long) f;
    }

    public static long d2lNaN(double d) {
        return (long) d;
    }

    public static long d2lInf(double d) {
        return (long) d;
    }

    public static int divByZeroLocal() {
        int lz = 0;
        return 10 / lz;
    }

    public static long ldivByZeroLocal() {
        long lz = 0L;
        return 10L / lz;
    }

    /**
     * ANCHOR-L2-154: long compare against a long constant with the long
     * operand spilled. Pre-fix the LCMP register-result arm SUB/SBB'd the
     * constant INTO the operand's spill slot (the ANCHOR-L2-061 defect,
     * fixed in the stack-stack twin only) and then read the destroyed
     * slot back: both the comparison result and every later use of the
     * long were garbage.
     */
    public static int lcmpSpilledOperand(long a, int n) {
        long b = a + 0x111111111L;
        long c = a * 0x100000001L;
        long d = a - 7L;
        int r;
        if (0x123456789L > a) {
            r = 1;
        } else if (0x123456789L == a) {
            r = 2;
        } else {
            r = 3;
        }
        return r + (int) (b + c + d) + n;
    }

    /**
     * ANCHOR-L2-146: dead throwing defs inside a try. Each load/div is
     * unused but must still trap (precise exceptions); DCE must keep them.
     * Pre-fix all three vanished (try body compiled to bare `return 1`).
     */
    public static int deadThrowObserved(int[] arr, int n) {
        try {
            int a = arr[n];
            int b = arr.length;
            int c = 1 / n;
            return 1;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * ANCHOR-L2-161 guard fixture, javac shape: a method that OPENS with an
     * infinite loop, so javac puts the loop head at bytecode offset 0 and the
     * back edge is a literal `goto 0` (measured: `9: goto 0`). Keep it as the
     * `goto 0` javac anchor, but note it does NOT carry the label-0 reference:
     * because it takes an argument, address 0 belongs to the argument-init
     * slot and its loop head lands at IR address 1. The method below is the
     * one the census is asserted on.
     */
    public static int branchToZero(int x) {
        while (true) {
            if (x > 0) {
                return x;
            }
            x--;
        }
    }

    static int twice(int v) {
        return v * 2;
    }

    /**
     * ANCHOR-L2-invariant-8 fixture: `a` is defined after the first call and
     * used after the second, so it genuinely spans a call and MUST take a
     * stack home -- callers preserve nothing (saveRegisters is a no-op in
     * every x86 frame), so EBX/ESI are not callee-saved here. A fixture with
     * no cross-call live value would let the audit pass vacuously.
     */
    public static int liveAcrossCall(int n) {
        int a = twice(n + 1);
        int b = twice(n + 3);
        return a + b;
    }

    /**
     * ANCHOR-L2-253 corpus: the SCSICDROMDriver.read shape. The local
     * block length is live across a 64-bit divide (a real CALL to
     * MathSupport.ldiv) and is then used by the 32-bit divide. While LDIV
     * was misclassified as trap-only, the allocator kept it in a pooled
     * register (guest: ESI) and the helper clobbered it; the following
     * idiv then divided by ldiv's leftover (zero).
     */
    public static int localAcrossLongDiv(long offset, int block) {
        int blockLength = twice(block);
        int lba = (int) (offset / blockLength);
        int nrBlocks = 2048 / blockLength;
        return lba * 1000 + nrBlocks;
    }

    /**
     * ANCHOR-L2-253 corpus: the LREM sibling of localAcrossLongDiv.
     */
    public static int localAcrossLongRem(long offset, int block) {
        int blockLength = twice(block);
        long rest = offset % blockLength;
        int nrBlocks = 2048 / blockLength;
        return (int) rest + nrBlocks;
    }

    static int bzSeed = 5;

    /**
     * Same shape with NO arguments, so no argument-init quad can occupy
     * address 0 (measured: with an argument the loop head lands at address 1).
     * The back edge here has to target address 0 directly -- `jmp _qb_0` --
     * which is exactly the shape the `prev_addr = -1` fix exists for: with
     * `prev_addr = 0` the first `checkLabel(0)` binds nothing, `_qb_0` stays
     * undefined, and the branch ships an unpatched rel32.
     */
    public static int branchToZeroNoArg() {
        while (true) {
            if (bzSeed > 0) {
                return bzSeed;
            }
            bzSeed--;
        }
    }

    /**
     * ANCHOR-L2-204 (G11/M2) fixtures: `a` is defined BEFORE a reference
     * putfield/putstatic and used AFTER it, so `a`'s live range spans the
     * store. `writeFieldBarrier` and `writeStaticBarrier` call the GC
     * write-barrier helper (`callJavaMethod(getPutfieldWriteBarrier())`,
     * GenericX86CodeGenerator:6763/:6789), and that helper is an ordinary
     * Java method: nothing preserves the caller-saved registers (`saveRegisters`
     * is a no-op in every x86 stack frame), so the pooled EBX/ESI die. The
     * emitter itself saves only ECX (:6757/:6764) plus the never-allocated
     * EAX/EDX scratch. Such a range therefore MUST take a stack home.
     *
     * The arithmetic on `n` is deliberately non-constant so `propagate`/
     * `foldConstants2` cannot sink or delete `a` across the store: a fixture
     * whose `a` was folded away would let the audit pass vacuously.
     */
    public static int putfieldSpansValue(PrimitiveTest self, Object v, int n) {
        int a = n * 7 + 3;
        self.iObj = v;
        int b = n * 11 + 5;
        return a + b;
    }

    public static int putstaticSpansValue(Object v, int n) {
        int a = n * 7 + 3;
        sObj = v;
        int b = n * 11 + 5;
        return a + b;
    }

    /**
     * ANCHOR-L2-246 BCE fixture: the index is defined once from a constant
     * and bounded by the freshly-allocated array's length -- the
     * <code>i &lt; arr.length</code> idiom. With E8 (BCE-LEN-COPY) landed the
     * branch refinement proves the index inside [0, 8) on the body edge: the
     * length read sits on a <em>copy</em> of the allocation result
     * (s5_2 = s4_3, the deSSA slot merge) and the sizes map follows the
     * copy, so <code>markElidableGuards</code> marks the ArrayAssignQuad
     * and the load's guard is elidable.
     *
     * Red proofs (L2PipelineTest#testBceElidableGuardRemoved):
     * (1) with BCE off (jnode.l2.bce=false) the deferred-stub guard label
     * $$cbfailed is present; (2) on the pre-E8 kernel (sizes keyed by the
     * allocation LHS only) this dynamic-bound shape kept its guard.
     */
    public static int bceElidable(int n) {
        int l1 = 0;
        int[] l2 = new int[8];
        while (l1 < l2.length) {
            int x = l2[l1];
            l1 += 1;
        }
        return n;
    }

    /**
     * ANCHOR-L2-246 BCE sibling fixture: the constant-bound geometry the
     * pass was originally validated on (bound written as a literal, not
     * read from the length ref). Pins that the copy-propagation fix did
     * not disturb the pre-E8 elision path.
     */
    public static int bceElidableConst(int n) {
        int l1 = 0;
        int[] l2 = new int[8];
        while (l1 < 8) {
            int x = l2[l1];
            l1 += 1;
        }
        return n;
    }

    /**
     * ANCHOR-L2-247 BCE counter-fixture: the index comes from an ARGUMENT, so
     * its interval is unknown at the loop entry and the guard is NOT elidable
     * (measured: marks=[]). Discriminates pass state: a broken analysis that
     * marked this shape too would drop this guard as well and the two probes
     * would emit identically.
     */
    public static int bceGuardKept(int i) {
        int[] l2 = new int[8];
        while (i < 8) {
            int x = l2[i];
            i += 1;
        }
        return i;
    }

    /**
     * ANCHOR-L2-242 compare-fold fixture (Sieve geometry): the branch bound is
     * a VARIABLE (size = 8190) whose single def is a copy chain ending in an
     * IntConstant. The SSA optimizer's simplify() does NOT fold this shape
     * (measured: with the fold disabled the branch stays
     * `if s3_4 >= s4_2`, the bound copy `s4_2 = 8190` survives to emission
     * and the compare is register-vs-register `cmp esi,ebx`);
     * foldConstantCompares chases the copy chain and rewrites the operand, so
     * the emitted compare is register-vs-immediate `cmp esi,0x00001FFE` and
     * the dead bound def is DCE'd.
     *
     * Red proof (L2PipelineTest#testBceFoldCompareToImmediate): comment out
     * the foldConstantCompares call in deSSAAndFixup -> no immediate compare.
     */
    static byte[] bceArr = new byte[8191];

    public static int bceFold(int n) {
        int size = 8190;
        for (int k = 2; k < size; k += 2) {
            bceArr[k] = 0;
        }
        return n;
    }

    /**
     * OPT-14 (ANCHOR-L2-249) trap-precision fixture: a hot loop with its
     * counter read three times per iteration and a GETFIELD inside the
     * body -- trap-only per isTrapOnly (direct load faulting like L1A,
     * no helper call; the array quads were measured UNSOUND to relax at
     * boot and stay real calls). Under ANCHOR-L2-249 the counter range is
     * NOT forced by the trap span, the loop-depth weights (ANCHOR-L2-248)
     * win it a GPR, and the increment emits as a register add. If
     * forcedSpills is naive and spans every isCallLike quad, the counter
     * is forced to [ebp] and the increment becomes a memory RMW: the
     * assertion fails.
     */
    public static int opt14TrapRegCounter(PrimitiveTest t, int n) {
        int k = 0;
        while (k < 6) {
            n += t.iInt;  // RefAssignQuad - trap-only, inside the body
            k += 2;       // induction increment
        }
        return n + k;
    }

    /**
     * OPT-14 (ANCHOR-L2-249) handler-live-in fixture, hole shape: x is
     * defined BEFORE the try, the try body is TRAP-ONLY (a GETFIELD on an
     * argument receiver: a direct faulting load, no call -- the array quads
     * were measured UNSOUND to relax at boot and stay real calls), the
     * catch does NOT touch x at all, and x is read only AFTER the join --
     * so the post-join read receives x over the HANDLER edge (the
     * exceptional path passes through the handler into the join). On the
     * exceptional transition the dispatcher leaves garbage in the pooled
     * registers, so x must take a stack home or the join reads a clobbered
     * value. This is the shape that crashed the early L2 boot: the
     * join-edge copy stored a dispatcher-zero (null) into x's stack home
     * and the next read dereferenced it.
     * Red proof (measured): disable the entry-span rule in forcedSpills --
     * x spans only the trap-only getfield, is not forced, and this
     * assertion fails. (Setting L2_TRAPREG=false is NOT a red proof here:
     * the legacy blanket rule also forces x, via the trap span.)
     */
    public static int opt14HandlerLiveIn(PrimitiveTest t, int n) {
        int x = n + 1;
        try {
            if (t.iInt == 0) {
                // trap-only body: getfield, no call
            }
        } catch (IndexOutOfBoundsException e) {
            // does NOT touch x: the join-edge copy is x's only handler-edge read
        }
        return x + 1;    // read AFTER the join, over the handler edge
    }

    /**
     * OPT-14 (ANCHOR-L2-252) emitter-cell fixture: a 4-byte array store
     * whose three operands are all method arguments. Under rule (d) they
     * take stack homes, so the L2PipelineTest guard overrides the REF
     * range's home to EBX post-allocation to force the exact
     * (ref REGISTER, ind STACK, rhs STACK) store cell. That cell picked
     * its value staging temp as EBX WITHOUT excluding the base register,
     * so with the ref EBX-homed it emitted
     * `push ebx; mov ebx,[value]; mov [ebx+eax*4+4],ebx; pop ebx` -- the
     * store went through the VALUE as the base pointer. This is the
     * long-unidentified mechanism behind the array-span relaxation's
     * "no strict subset is boot-green" bisection (ANCHOR-L2-249), and it
     * is unreachable under the shipped rule (d): every array-quad ref is
     * stack-homed there (forced, or an argument, which the allocator
     * never register-allocates).
     */
    public static void opt14ArrStoreRegBase(int[] a, int i, int v) {
        a[i] = v;
    }

    /**
     * OPT-14 (ANCHOR-L2-252) natural-shape fixture. The ref comes from a
     * static field (getstatic, NOT a method argument), so under the relaxed
     * leg (jnode.l2.arrayforce=false) the allocator may keep its home in a
     * register while the index and the store value are arguments and hence
     * inherently stack-homed -- the (ref REGISTER, ind STACK, rhs STACK)
     * 4-byte store cell is then reached WITHOUT any post-allocation
     * override. This is the shape that made every array-span relaxation
     * bisection leg non-boot-green before ANCHOR-L2-252 fixed the value
     * staging temp. Under the shipped rule (d) the ref is forced to a
     * stack home, so this shape compiles through the (ref STACK, ...)
     * cells and never reaches the bug.
     */
    private static final int[] opt14StaticArr = new int[8];

    public static void opt14RegRefStore(int i, int v) {
        opt14StaticArr[i] = v;
    }

    /**
     * ANCHOR-L2-255 (SCCP-lite) fixtures: constant-true, constant-false, a
     * non-constant branch, and a constant-true branch inside a try whose
     * handler must survive the unreachable sweep.
     */
    public static int constBranchTrue(int x) {
        int a = 2;
        if (a > 1) {
            return x + 1;
        } else {
            return x + 2;
        }
    }

    public static int constBranchFalse(int x) {
        int a = 2;
        if (a < 1) {
            return x + 1;
        } else {
            return x + 2;
        }
    }

    public static int constBranchNonConst(int x) {
        if (x > 1) {
            return x + 1;
        } else {
            return x + 2;
        }
    }

    /** ANCHOR-L2-259: initialization-free callees eligible for inlining. */
    public static final class MergedBranchCallee {
        public static boolean leapPredicate(int year) {
            return year % 4 == 0;
        }

        public static long floorDivide(long value, long divisor) {
            if (value >= 0) {
                return value / divisor;
            }
            return (value + 1) / divisor - 1;
        }
    }

    /**
     * ANCHOR-L2-259: after inlining, the leap predicate's merged result has
     * one definition on each predecessor. Its last assignment is not proof
     * that the value is constant on every path, so its test must survive.
     */
    public static long mergedBranchNotConstant(int year, int month, int day) {
        long value = -2L + 365L * (year - 1L) + day;
        value += (year - 1L) / 4L;
        if (month > 0) {
            value += (367L * month - 362L) / 12L;
        } else {
            value += MergedBranchCallee.floorDivide(367L * month - 362L, 12L);
        }
        if (month > 2) {
            value -= MergedBranchCallee.leapPredicate(year) ? 1 : 2;
        }
        return value;
    }

    public static int constBranchWithHandler(int x) {
        int a = 2;
        try {
            if (a > 1) {
                return x + 1;
            } else {
                return x + 2;
            }
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * ANCHOR-L2-256 (cold fast path) fixtures: a small array-length-bound
     * loop (< 64 bytecode bytes) and a large one (>= 64), used to prove the
     * interval analysis is skipped for the small method and kept for the
     * large one. The elision removes the `$$cbfailed` bounds-check label.
     */
    public static int smallArrayLoop(int[] unused) {
        int[] a = new int[8];
        int s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
        }
        return s;
    }

    public static int largeArrayLoop(int[] unused) {
        int[] a = new int[8];
        int s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
            s += a[i] * 2;
            s += a[i] * 3;
            s += a[i] * 4;
            s += a[i] * 5;
            s += a[i] * 6;
            s += a[i] * 7;
            s += a[i] * 8;
        }
        return s;
    }

    /**
     * ANCHOR-L2-258: exact multiplyToLen loop shape. The second outer
     * iteration must update z[1] to 4 (and z[2] to 13).
     */
    public static int multiplyToLenReset() {
        int[] x = {1, 2, 3};
        int[] y = {4, 5};
        int[] z = new int[x.length + y.length];
        int xstart = x.length - 1;
        int ystart = y.length - 1;
        long carry = 0;
        for (int j = ystart, k = ystart + 1 + xstart; j >= 0; j--, k--) {
            long product = (y[j] & 0xffffffffL) * (x[xstart] & 0xffffffffL) + carry;
            z[k] = (int) product;
            carry = product >>> 32;
        }
        z[xstart] = (int) carry;
        for (int i = xstart - 1; i >= 0; i--) {
            carry = 0;
            for (int j = ystart, k = ystart + 1 + i; j >= 0; j--, k--) {
                long product = (y[j] & 0xffffffffL) * (x[i] & 0xffffffffL)
                    + (z[k] & 0xffffffffL) + carry;
                z[k] = (int) product;
                carry = product >>> 32;
            }
            z[i] = (int) carry;
        }
        return z[1] == 4 && z[2] == 13 && z[3] == 22 && z[4] == 15 ? 1 : 0;
    }

    /** ANCHOR-L2-257 fixture: a multi-definition variable that must NOT be
     * coalesced. smallArrayLoop above supplies the safe cross-block copy. */
    public static int noCoalesceMultiDef(int x) {
        int a = x + 1;
        if (x > 0) {
            a = x + 2;
        }
        int b = a;
        return b;
    }
}
