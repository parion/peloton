package android.support.v4.os;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

/** What a media app sends its search results to. The name and the bytes are fixed by Android's media library, which this app
 *  does without: the other side looks this class up by name. Used by Music. */
public class ResultReceiver implements Parcelable {
    public interface Done { void got(int code, Bundle data); }
    private final Done done;
    private final IBinder binder = new Binder() {
        @Override protected boolean onTransact(int code, Parcel in, Parcel reply, int flags) throws android.os.RemoteException {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, in, reply, flags);
            in.enforceInterface("android.support.v4.os.IResultReceiver");
            int result = in.readInt(); done.got(result, in.readInt() != 0 ? Bundle.CREATOR.createFromParcel(in) : null);
            return true;
        }
    };
    public ResultReceiver(Done d) { done = d; }
    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(Parcel p, int flags) { p.writeStrongBinder(binder); }
    public static final Creator<ResultReceiver> CREATOR = new Creator<ResultReceiver>() {
        @Override public ResultReceiver createFromParcel(Parcel p) { p.readStrongBinder(); return new ResultReceiver((c, d) -> { }); }
        @Override public ResultReceiver[] newArray(int n) { return new ResultReceiver[n]; }
    };
}
