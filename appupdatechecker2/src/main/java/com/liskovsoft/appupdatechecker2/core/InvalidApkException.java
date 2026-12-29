package com.liskovsoft.appupdatechecker2.core;

/** NEWTUBE(update-errors): the download finished, but the file isn't the advertised update. */
public final class InvalidApkException extends IllegalStateException {
    public InvalidApkException(String message) {
        super(message);
    }
}
