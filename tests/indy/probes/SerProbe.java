import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;

public class SerProbe implements Serializable {
    private static final long serialVersionUID = 1L;
    static final class Item implements Serializable {
        private static final long serialVersionUID = 1L;
        int value;
        Item(int v) { value = v; }
    }
    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ObjectOutputStream oos = new ObjectOutputStream(bos);
        oos.writeObject(new Item(42));
        oos.close();
        ObjectInputStream ois = new ObjectInputStream(
                new ByteArrayInputStream(bos.toByteArray()));
        Item item = (Item) ois.readObject();
        ois.close();
        System.out.println("SER=" + item.value);
        System.out.println("SER-DONE");
    }
}
