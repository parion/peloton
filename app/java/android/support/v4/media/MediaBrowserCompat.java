package android.support.v4.media;

import android.media.MediaDescription;
import android.os.Parcel;
import android.os.Parcelable;

/** Only here so that search results from a media app can be read: they arrive under this class name. See ResultReceiver. */
public final class MediaBrowserCompat {
    public static class MediaItem implements Parcelable {
        public final int flags;
        public final MediaDescription description;
        MediaItem(Parcel p) { flags = p.readInt(); description = MediaDescription.CREATOR.createFromParcel(p); }
        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel p, int f) { p.writeInt(flags); description.writeToParcel(p, f); }
        public static final Creator<MediaItem> CREATOR = new Creator<MediaItem>() {
            @Override public MediaItem createFromParcel(Parcel p) { return new MediaItem(p); }
            @Override public MediaItem[] newArray(int n) { return new MediaItem[n]; }
        };
    }
}
