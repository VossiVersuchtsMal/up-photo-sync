package app.upforphotos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.upforphotos.R
import app.upforphotos.net.ServerCertificate
import java.text.DateFormat
import java.util.Date

/** Asks whether to trust a certificate that Android does not accept on its own. */
@Composable
internal fun CertificateDialog(certificate: ServerCertificate, onTrust: () -> Unit, onDecline: () -> Unit) {
    val changed = certificate.replacesConfirmed
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(stringResource(if (changed) R.string.certificate_changed else R.string.certificate_question)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (changed) R.string.certificate_changed_info else R.string.certificate_info))
                Detail(R.string.certificate_server, certificate.address)
                Detail(R.string.certificate_subject, certificate.subject)
                Detail(
                    R.string.certificate_expires,
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(certificate.validUntilMillis)),
                )
                Detail(
                    R.string.certificate_fingerprint,
                    certificate.fingerprint.uppercase().chunked(2).chunked(8).joinToString("\n") { it.joinToString(":") },
                    FontFamily.Monospace,
                )
            }
        },
        confirmButton = { TextButton(onClick = onTrust) { Text(stringResource(R.string.certificate_trust)) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Detail(label: Int, value: String, font: FontFamily? = null) = Column {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    Text(value, color = MaterialTheme.colorScheme.onSurface, fontFamily = font)
}
