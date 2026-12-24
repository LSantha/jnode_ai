import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;

/**
 * Exercises the Java 8 reflection additions: Executable, Parameter,
 * Method.isDefault, repeatable/type annotations and AnnotatedType.
 */
public class ReflectionProbe {
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD, ElementType.PARAMETER, ElementType.TYPE_USE})
    @interface Tag { String value(); }

    @Tag("type")
    static class Base<T> {
        @Tag("method")
        public String hello(@Tag("param") String name) { return name; }
    }

    interface Greeter {
        default String greet(String who) { return "hi " + who; }
    }

    public static void main(String[] args) throws Exception {
        Class<?> c = Base.class;
        Method m = c.getDeclaredMethod("hello", String.class);
        System.out.println("EXEC=" + (m instanceof Executable) + "/" + m.getParameterCount());
        System.out.flush();
        Parameter p = m.getParameters()[0];
        System.out.println("PARAM=" + p.isNamePresent() + "/" + p.getParameterizedType().getTypeName());
        System.out.flush();
        Method g = Greeter.class.getDeclaredMethod("greet", String.class);
        System.out.println("DEFAULT=" + g.isDefault());
        System.out.flush();
        System.out.println("ANNOT=" + m.getAnnotation(Tag.class).value());
        System.out.flush();
        System.out.println("TYPEANN=" + m.getAnnotatedReturnType().getType().getTypeName());
        System.out.flush();
        System.out.println("SUPER=" + (c.getAnnotatedSuperclass() != null));
        System.out.println("INTER=" + c.getAnnotatedInterfaces().length);
        System.out.flush();
        System.out.println("REFLECT-DONE");
        System.out.flush();
    }
}
