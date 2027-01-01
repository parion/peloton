package org.schabi.newpipe.extractor;

/** Only here so that NewPipe can be told what an address is: it reads the kind under this class name. See Video. */
public final class StreamingService { public enum LinkType { NONE, STREAM, CHANNEL, PLAYLIST } }
