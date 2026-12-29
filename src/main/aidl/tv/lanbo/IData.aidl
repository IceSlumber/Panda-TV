package tv.lanbo;
import tv.lanbo.IPlayer;
import android.os.ParcelFileDescriptor;
interface IData {
 oneway void listen(String ip, String scope, IPlayer owner);
 oneway void changed(IPlayer owner);
 oneway void stopListening(IPlayer owner);
 void submit(int kind, in ParcelFileDescriptor socket, IPlayer owner);
}
