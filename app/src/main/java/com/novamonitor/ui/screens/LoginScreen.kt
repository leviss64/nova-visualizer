package com.novamonitor.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.novamonitor.R
import com.novamonitor.model.MonitorError
import com.novamonitor.ui.NovaViewModel
import com.novamonitor.ui.components.CtaButton
import com.novamonitor.ui.components.ErrorBanner
import com.novamonitor.ui.components.NovaIcons
import com.novamonitor.ui.components.NovaOrbitMark

/**
 * Tela de conexão: IP (ou auto), credenciais FTP do Aurora e credenciais
 * NOVA do monitoramento. Ao conectar, o app abre o painel principal.
 */
@Composable
fun LoginScreen(vm: NovaViewModel) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val session = vm.session

    var ip by rememberSaveable { mutableStateOf(session.savedIp()) }
    var ftpUser by rememberSaveable { mutableStateOf(session.savedFtpUser()) }
    var ftpPass by rememberSaveable { mutableStateOf(session.savedFtpPass()) }
    var novaUser by rememberSaveable { mutableStateOf(session.savedNovaUser()) }
    var novaPass by rememberSaveable { mutableStateOf(session.savedNovaPass()) }
    var save by rememberSaveable { mutableStateOf(true) }
    var showFtpPass by rememberSaveable { mutableStateOf(false) }
    var showNovaPass by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(20.dp))
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            // Brilho suave atrás da marca.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(MaterialTheme.colorScheme.primary.copy(alpha = .28f), Color.Transparent),
                        ),
                        CircleShape,
                    )
            )
            NovaOrbitMark(96.dp)
        }
        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(R.string.connect_title),
            style = MaterialTheme.typography.headlineLargeEmphasized,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.connect_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(26.dp))

        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
        ) {
            Column(
                Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text(stringResource(R.string.connect_ip_label)) },
                    placeholder = { Text(stringResource(R.string.connect_ip_placeholder)) },
                    leadingIcon = { Icon(NovaIcons.Wifi, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                Text(stringResource(R.string.connect_ftp_section), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    stringResource(R.string.connect_ftp_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = ftpUser,
                    onValueChange = { ftpUser = it },
                    label = { Text(stringResource(R.string.connect_user_label)) },
                    leadingIcon = { Icon(NovaIcons.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = ftpPass,
                    onValueChange = { ftpPass = it },
                    label = { Text(stringResource(R.string.connect_pass_label)) },
                    leadingIcon = { Icon(NovaIcons.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton({ showFtpPass = !showFtpPass }) {
                            Icon(if (showFtpPass) NovaIcons.VisibilityOff else NovaIcons.Visibility, contentDescription = null)
                        }
                    },
                    visualTransformation = if (showFtpPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                Text(stringResource(R.string.connect_nova_section), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    stringResource(R.string.connect_nova_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = novaUser,
                    onValueChange = { novaUser = it },
                    label = { Text(stringResource(R.string.connect_user_label)) },
                    leadingIcon = { Icon(NovaIcons.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = novaPass,
                    onValueChange = { novaPass = it },
                    label = { Text(stringResource(R.string.connect_pass_label)) },
                    leadingIcon = { Icon(NovaIcons.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton({ showNovaPass = !showNovaPass }) {
                            Icon(if (showNovaPass) NovaIcons.VisibilityOff else NovaIcons.Visibility, contentDescription = null)
                        }
                    },
                    visualTransformation = if (showNovaPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = save, onCheckedChange = { save = it })
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.connect_save_credentials),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                conn.error?.let { ErrorBanner(MonitorError.Generic(it)) }

                CtaButton(
                    text = if (conn.busy) stringResource(R.string.connecting) else stringResource(R.string.connect_button),
                    loading = conn.busy,
                    onClick = { vm.connect(ip, ftpUser, ftpPass, novaUser, novaPass, save) },
                )
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}
