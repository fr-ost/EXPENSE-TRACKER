import java.lang.reflect.Method;

/**
 * Hands SMS to the phone's telephony as if they had come from the network, so
 * they go the whole way a real one goes. For emulated phones: from Android 12
 * on, their modem no longer takes messages from a sender with a name.
 *
 *     CLASSPATH=smsin.dex app_process / SmsIn <hex of the PDU> ...
 *
 * Needs the phone's root. Telephony only takes messages of class 1 this way.
 * Built and put on the phone by start-phone.sh, used by phone.py.
 */
public class SmsIn {
    public static void main(String[] pdus) throws Exception {
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "isms");
        Object sms = Class.forName("com.android.internal.telephony.ISms$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
        int subscription = (int) sms.getClass().getMethod("getPreferredSmsSubscription").invoke(sms);
        for (Method method : sms.getClass().getMethods()) {
            if (!method.getName().equals("injectSmsPduForSubscriber")) continue;
            Class<?>[] types = method.getParameterTypes();
            for (String hex : pdus) {
                byte[] pdu = new byte[hex.length() / 2];
                for (int i = 0; i < pdu.length; i++) pdu[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
                Object[] values = new Object[types.length];
                for (int i = 0; i < types.length; i++) values[i] = types[i] == int.class ? (Object) subscription : types[i] == byte[].class ? pdu : types[i] == String.class ? "3gpp" : null;
                method.invoke(sms, values);
                System.out.println("handed in");
            }
        }
    }
}
