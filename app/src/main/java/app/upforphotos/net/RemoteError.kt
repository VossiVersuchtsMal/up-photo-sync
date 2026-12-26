package app.upforphotos.net

import java.io.IOException

/**
 * @property stopsRun the whole run is pointless after this error
 * @property needsUser retrying will not help until the user changes something
 */
enum class ErrorKind(val stopsRun: Boolean, val needsUser: Boolean) {
    BAD_URL(true, true),
    HOST_UNKNOWN(true, false),
    UNREACHABLE(true, false),
    TIMEOUT(true, false),
    CERTIFICATE(true, true),
    REDIRECT(true, true),
    AUTH(true, true),
    FORBIDDEN(true, true),
    NOT_FOUND(true, true),
    READ_ONLY(true, true),
    NO_SPACE(true, false),
    BUSY(true, false),
    TOO_LARGE(false, true),
    FILE_CHANGED(false, false),
    FILE_UNREADABLE(false, false),
    NAME_CONFLICT(false, true),
    OTHER(false, false),
}

class RemoteException(val kind: ErrorKind, val detail: String = "", cause: Throwable? = null) :
    IOException("$kind $detail".trim(), cause)
