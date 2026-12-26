package tv.lanbo;
import tv.lanbo.IPlayer;
import android.os.ParcelFileDescriptor;
interface IData {
 oneway void listen(String ip, IPlayer owner);
 oneway void stopListening(IPlayer owner);
 void submit(int kind, in ParcelFileDescriptor socket, IPlayer owner);
}
