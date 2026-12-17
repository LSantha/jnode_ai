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
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; if not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.ant.taskdefs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import jdk.internal.org.objectweb.asm.ClassWriter;
import jdk.internal.org.objectweb.asm.MethodVisitor;
import jdk.internal.org.objectweb.asm.Opcodes;

import org.apache.tools.ant.BuildException;
import org.apache.tools.ant.Project;
import org.apache.tools.ant.types.FileSet;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Tests for {@link NativeCheckTask}: the matching rules must be the ones of
 * {@code ClassDecoder} (receiver prepended for instance methods, static
 * replacement required, return type ignored), and the baseline must
 * suppress known missing methods.
 */
public class NativeCheckTaskTest {
    private File dir;

    @Before
    public void setUp() throws IOException {
        dir = File.createTempFile("native-check", "");
        if (!dir.delete() || !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
    }

    @After
    public void tearDown() {
        delete(dir);
    }

    @Test
    public void testInstanceNativeWithReceiver() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "foo",
            "(Lp/C;I)V"));

        createTask(null).execute();
    }

    @Test
    public void testStaticNativeIgnoresReturnType() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE,
            "bar", "(Ljava/lang/String;)J"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "bar",
            "(Ljava/lang/String;)V"));

        createTask(null).execute();
    }

    @Test
    public void testMissingReceiverFails() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "foo", "(I)V"));

        expectFailure(null);
    }

    @Test
    public void testMissingMethodFails() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "other", "(I)V"));

        expectFailure(null);
    }

    @Test
    public void testNonStaticReplacementFails() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC, "foo", "(Lp/C;I)V"));

        expectFailure(null);
    }

    @Test
    public void testBaselineSuppressesKnownMissing() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"));

        final File baseline = new File(dir, "baseline.txt");
        writeText(baseline, "# known missing\np.C#foo(I)\n");

        createTask(baseline).execute();
    }

    @Test
    public void testStaleBaselineDoesNotFail() throws Exception {
        writeClass("p/C", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "foo",
            "(Lp/C;I)V"));

        final File baseline = new File(dir, "baseline.txt");
        writeText(baseline, "p.C#foo(I)\n");

        // the entry is stale (implemented), it must only be reported
        createTask(baseline).execute();
    }

    @Test
    public void testHtmlReport() throws Exception {
        writeClass("p/C",
            method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V"),
            method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "missing", "()V"));
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "foo",
            "(Lp/C;I)V"));

        final File report = new File(dir, "report/report.html");
        final NativeCheckTask task = createTask(null);
        task.setFailOnError(false);
        task.setReport(report);
        task.execute();

        assertTrue(report.exists());
        final String html = readFile(report);
        assertTrue(html.contains("p.C"));
        assertTrue(html.contains("p.NativeC.foo"));
        assertTrue(html.contains("empty stub")); // test methods have empty bodies
        assertTrue(html.contains("missing()V"));
        assertTrue(html.contains("MISSING_METHOD"));
    }

    @Test
    public void testClasslibJarIsChecked() throws Exception {
        writeClass("p/NativeC", method(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "foo",
            "(Lp/C;I)V"));

        final File jar = new File(dir, "classlib.jar");
        final JarOutputStream out = new JarOutputStream(new FileOutputStream(jar));
        try {
            out.putNextEntry(new JarEntry("p/C.class"));
            out.write(createClassBytes("p/C",
                method(Opcodes.ACC_PUBLIC | Opcodes.ACC_NATIVE, "foo", "(I)V")));
            out.closeEntry();
        } finally {
            out.close();
        }

        final NativeCheckTask task = createTask(null);
        task.setClasslib(jar);
        task.execute();
    }

    private NativeCheckTask createTask(File baseline) {
        final NativeCheckTask task = new NativeCheckTask();
        final Project project = new Project();
        project.init();
        project.setBaseDir(dir);
        task.setProject(project);
        task.setFailOnError(true);
        if (baseline != null) {
            task.setBaseline(baseline);
        }

        final FileSet fs = new FileSet();
        fs.setDir(dir);
        fs.setIncludes("**/*.class");
        task.addFileSet(fs);

        return task;
    }

    private void expectFailure(File baseline) throws Exception {
        try {
            createTask(baseline).execute();
            fail("BuildException expected");
        } catch (BuildException ex) {
            // expected
        }
    }

    private void writeClass(String className, MethodSpec... methods) throws IOException {
        final File file = new File(dir, className + ".class");
        file.getParentFile().mkdirs();
        final OutputStream out = new FileOutputStream(file);
        try {
            out.write(createClassBytes(className, methods));
        } finally {
            out.close();
        }
    }

    private static byte[] createClassBytes(String className, MethodSpec... methods) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_5, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null,
            "java/lang/Object", null);

        for (MethodSpec m : methods) {
            final MethodVisitor mv =
                cw.visitMethod(m.access, m.name, m.desc, null, null);
            if ((m.access & Opcodes.ACC_NATIVE) == 0) {
                mv.visitCode();
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(0, 0);
            }
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void writeText(File file, String text) throws IOException {
        final Writer writer = new OutputStreamWriter(new FileOutputStream(file), "US-ASCII");
        try {
            writer.write(text);
        } finally {
            writer.close();
        }
    }

    private static String readFile(File file) throws IOException {
        final StringBuilder text = new StringBuilder();
        final Reader reader = new InputStreamReader(new FileInputStream(file), "UTF-8");
        try {
            final char[] buffer = new char[4096];
            int n;
            while ((n = reader.read(buffer)) > 0) {
                text.append(buffer, 0, n);
            }
        } finally {
            reader.close();
        }
        return text.toString();
    }

    private static MethodSpec method(int access, String name, String desc) {
        return new MethodSpec(access, name, desc);
    }

    private static void delete(File file) {
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    delete(child);
                }
            }
        }
        file.delete();
    }

    private static class MethodSpec {
        private final int access;
        private final String name;
        private final String desc;

        MethodSpec(int access, String name, String desc) {
            this.access = access;
            this.name = name;
            this.desc = desc;
        }
    }
}
