import java.lang.reflect.Method;

/** Hands a message (hex of its PDU) to the phone's telephony, as if it had come from the network. Runs with app_process, as root or shell. */
public class SmsIn {
    public static void main(String[] args) throws Exception {
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "isms");
        Object sms = Class.forName("com.android.internal.telephony.ISms$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
        int sub = 1;
        try {
            sub = (int) sms.getClass().getMethod("getPreferredSmsSubscription").invoke(sms);
        } catch (Exception e) {
            System.out.println("no preferred subscription: " + e);
        }
        System.out.println("subscription " + sub);
        for (String hex : args) {
            byte[] pdu = new byte[hex.length() / 2];
            for (int i = 0; i < pdu.length; i++) pdu[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
            for (Method method : sms.getClass().getMethods()) {
                if (!method.getName().equals("injectSmsPduForSubscriber")) continue;
                System.out.println(method);
                Class<?>[] types = method.getParameterTypes();
                Object[] values = new Object[types.length];
                for (int i = 0; i < types.length; i++) values[i] = types[i] == int.class ? (Object) sub : types[i] == byte[].class ? pdu : types[i] == String.class ? "3gpp" : null;
                method.invoke(sms, values);
                System.out.println("handed in");
            }
        }
    }
}
