/*
 * JNode native replacement for java.lang.reflect.Executable.
 */
package java.lang.reflect;

/**
 * @see java.lang.reflect.Executable
 */
class NativeExecutable {

    /**
     * @see Executable#getParameters0()
     */
    private static Parameter[] getParameters0(Executable executable) {
        // No MethodParameters attribute support in JNode's VmMethod; the
        // caller synthesizes parameters from the descriptor.
        return null;
    }

    /**
     * @see Executable#getTypeAnnotationBytes0()
     */
    private static byte[] getTypeAnnotationBytes0(Executable executable) {
        return null;
    }
}
