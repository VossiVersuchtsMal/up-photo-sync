package app.upforphotos.ui

import androidx.annotation.StringRes
import app.upforphotos.R
import app.upforphotos.net.ErrorKind

@get:StringRes
val ErrorKind.message: Int
    get() = when (this) {
        ErrorKind.BAD_URL -> R.string.err_bad_url
        ErrorKind.HOST_UNKNOWN -> R.string.err_host
        ErrorKind.UNREACHABLE -> R.string.err_unreachable
        ErrorKind.TIMEOUT -> R.string.err_timeout
        ErrorKind.CERTIFICATE -> R.string.err_certificate
        ErrorKind.REDIRECT -> R.string.err_redirect
        ErrorKind.AUTH -> R.string.err_auth
        ErrorKind.FORBIDDEN -> R.string.err_forbidden
        ErrorKind.NOT_FOUND -> R.string.err_not_found
        ErrorKind.READ_ONLY -> R.string.err_read_only
        ErrorKind.NO_SPACE -> R.string.err_space
        ErrorKind.BUSY -> R.string.err_busy
        ErrorKind.TOO_LARGE -> R.string.err_too_large
        ErrorKind.FILE_CHANGED -> R.string.err_changed
        ErrorKind.FILE_UNREADABLE -> R.string.err_unreadable
        ErrorKind.NAME_CONFLICT -> R.string.err_conflict
        ErrorKind.OTHER -> R.string.err_other
    }

/** The server did not answer at all, so the network of the phone may be the reason. */
val ErrorKind.isNetwork get() = this == ErrorKind.TIMEOUT || this == ErrorKind.UNREACHABLE || this == ErrorKind.HOST_UNKNOWN
