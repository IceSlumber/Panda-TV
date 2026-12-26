package tv.lanbo;
import android.os.ParcelFileDescriptor;
interface IPlayer {
 oneway void ready(boolean ok);
 ParcelFileDescriptor query(String request);
 int state(int generation);
}
