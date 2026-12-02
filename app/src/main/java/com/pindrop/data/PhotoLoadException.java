package com.pindrop.data;

import java.io.IOException;

/** Safe player-facing error; never attach raw HTTP exceptions or credentials. */
public final class PhotoLoadException extends IOException {
    public PhotoLoadException(String message) { super(message); }
}
