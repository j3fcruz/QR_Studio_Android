import java.lang.reflect.*;
import java.util.*;
/** Runs @Test methods of the named classes by reflection. Exit code 1 if anything fails. */
public class MiniRunner {
    public static void main(String[] args) throws Exception {
        int pass = 0, fail = 0;
        for (String cn : args) {
            Class<?> c = Class.forName(cn);
            List<Method> before = new ArrayList<>(), after = new ArrayList<>(), tests = new ArrayList<>();
            for (Method m : c.getMethods()) {
                if (m.isAnnotationPresent(org.junit.Before.class)) before.add(m);
                if (m.isAnnotationPresent(org.junit.After.class)) after.add(m);
                if (m.isAnnotationPresent(org.junit.Test.class)) tests.add(m);
            }
            tests.sort(Comparator.comparing(Method::getName));
            for (Method t : tests) {
                Object inst = c.getDeclaredConstructor().newInstance();
                String id = c.getSimpleName() + "." + t.getName();
                try {
                    for (Method b : before) b.invoke(inst);
                    try { t.invoke(inst); } finally { for (Method a : after) a.invoke(inst); }
                    pass++; System.out.println("PASS  " + id);
                } catch (InvocationTargetException e) {
                    fail++; System.out.println("FAIL  " + id + "  ->  " + e.getCause());
                }
            }
        }
        System.out.println("\n" + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
