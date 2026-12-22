package com.slowcore.nativo.ui

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.playback.CrossfadeSetting
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.ui.backdrop.PlayerBackground
import com.slowcore.nativo.ui.backdrop.PlayerVisual
import com.slowcore.studio.LoopPoint
import com.slowcore.studio.LoopRange
import com.slowcore.studio.LoopState
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode

/**
 * A fila (N5.1d), como em `PlaylistQueuePanel.tsx`: tocar, adicionar, "Organizar" (subir, descer e tirar) e a
 * passagem suave. Abre já na altura toda e na música que está tocando.
 */
@Composable
internal fun QueueSheet(state: PlayerUiState, connection: PlayerConnection, onAdd: () -> Unit, onDismiss: () -> Unit) {
    var organizing by rememberSaveable { mutableStateOf(false) }
    val many = state.queueTitles.size > 1
    // com o celular deitado a passagem suave rola junto com a lista, para sobrar lugar para as músicas
    val short = LocalConfiguration.current.screenHeightDp < 480
    Sheet("Fila (${state.queueTitles.size})", onDismiss, actions = {
        if (many) SmallButton(if (organizing) "Concluir" else "Organizar", on = organizing) { organizing = !organizing }
        SmallButton("Adicionar", icon = R.drawable.ic_add, onClick = onAdd)
    }) {
        // a música de antes da atual aparece no topo, para dar noção de onde ela está
        val list = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
        LazyColumn(Modifier.weight(1f, fill = false), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(state.queueTitles) { i, title ->
                QueueRow(
                    position = i + 1,
                    title = title,
                    rate = state.rateLabel.takeIf { i == state.index },
                    organizing = organizing && many,
                    last = i == state.queueTitles.lastIndex,
                    onPlay = { connection.jumpTo(i) },
                    onMove = { connection.move(i, i + it) },
                    onRemove = { connection.removeAt(i) },
                )
            }
            if (many && short) item { CrossfadeCard(state, connection) }
        }
        if (many && !short) CrossfadeCard(state, connection)
    }
}

/** [rate] só vem na música que está tocando; ela não pode ser tirada da fila, como no app antigo. */
@Composable
private fun QueueRow(
    position: Int,
    title: String,
    rate: String?,
    organizing: Boolean,
    last: Boolean,
    onPlay: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val current = rate != null
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (current) StudioColors.Violet.copy(alpha = 0.1f) else Color.Transparent)
            .border(1.dp, if (current) StudioColors.Violet.copy(alpha = 0.6f) else Color.Transparent, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .clickable(onClickLabel = "tocar", role = Role.Button, onClick = onPlay)
                .semantics { if (current) stateDescription = "música atual" }
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (current) Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = StudioColors.VioletLight, modifier = Modifier.size(16.dp))
            Text(
                "$position. $title",
                color = if (current) StudioColors.VioletLight else StudioColors.Text,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // organizando, os botões precisam do lugar
            if (rate != null && !organizing) Text(rate, color = StudioColors.VioletLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (organizing) {
            OrganizeButton(R.drawable.ic_expand_less, "Subir $title", enabled = position > 1) { onMove(-1) }
            OrganizeButton(R.drawable.ic_expand_more, "Descer $title", enabled = !last) { onMove(1) }
            OrganizeButton(R.drawable.ic_close, "Tirar $title da fila", enabled = !current, onClick = onRemove)
        }
    }
}

@Composable
internal fun OrganizeButton(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = StudioColors.Text, disabledContentColor = StudioColors.Text.copy(alpha = 0.3f)),
        modifier = Modifier.size(48.dp),
    ) { Icon(painterResource(icon), contentDescription = label) }
}

/** N4.7c3: mistura o fim de uma música com o começo da próxima. */
@Composable
private fun CrossfadeCard(state: PlayerUiState, connection: PlayerConnection) {
    val setting = state.crossfade
    // o arraste muda só o número na tela; o ajuste vai para o tocador ao soltar
    var seconds by remember(setting.seconds) { mutableFloatStateOf(setting.seconds.toFloat()) }
    Panel {
        SwitchRow("Passagem suave", state.crossfadeStatus, setting.enabled) { connection.setCrossfade(setting.copy(enabled = it)) }
        if (setting.enabled) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val shown = "${CrossfadeSetting.clampSeconds(seconds.toDouble())} s"
                Slider(
                    value = seconds,
                    onValueChange = { seconds = it },
                    onValueChangeFinished = { connection.setCrossfade(setting.copy(seconds = CrossfadeSetting.clampSeconds(seconds.toDouble()))) },
                    valueRange = CrossfadeSetting.MIN_SECONDS.toFloat()..CrossfadeSetting.MAX_SECONDS.toFloat(),
                    steps = CrossfadeSetting.MAX_SECONDS - CrossfadeSetting.MIN_SECONDS - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = StudioColors.VioletLight,
                        activeTrackColor = StudioColors.Violet,
                        inactiveTrackColor = StudioColors.Border,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = "Duração da passagem suave"
                            stateDescription = shown
                        },
                )
                Text(shown, color = StudioColors.VioletLight, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private enum class MorePanel { Sleep, Section }

/** As outras funções do tocador (N5.1d). O timer e o trecho abrem aqui mesmo, um de cada vez. */
@Composable
internal fun MoreSheet(
    state: PlayerUiState,
    connection: PlayerConnection,
    now: Long,
    /** A música atual na biblioteca; null se ela foi aberta direto do celular. */
    track: LibraryTrack?,
    onVisual: () -> Unit,
    onReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<MorePanel?>(null) }
    val toggle = { panel: MorePanel -> open = if (open == panel) null else panel }
    Sheet("Mais opções", onDismiss) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OptionRow(
                R.drawable.ic_bedtime,
                "Timer para dormir",
                state.sleepStatus(now),
                color = StudioColors.Cyan.takeIf { state.sleepMode != SleepTimerMode.OFF },
                expanded = open == MorePanel.Sleep,
            ) { toggle(MorePanel.Sleep) }
            if (open == MorePanel.Sleep) SleepPanel(state, connection)
            OptionRow(
                R.drawable.ic_section,
                "Repetir trecho",
                LoopRange.formatSectionSummary(state.loop),
                color = StudioColors.Amber.takeIf { state.loop.sectionActive },
                expanded = open == MorePanel.Section,
            ) { toggle(MorePanel.Section) }
            if (open == MorePanel.Section) SectionPanel(state.loop, connection)
            OptionRow(R.drawable.ic_palette, "Visual do Player", PlayerVisual.get(LocalContext.current).summary, onClick = onVisual)
            RadioRow(track?.videoId, track?.title ?: state.title, if (track != null) track.author else state.artist, onDismiss)
            OptionRow(R.drawable.ic_folder, "Trocar arquivos", "Escolher outras músicas do celular", onClick = onReplace)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SleepPanel(state: PlayerUiState, connection: PlayerConnection) {
    var typed by rememberSaveable { mutableStateOf("") }
    val minutesTyped = SleepTimerLogic.parseCustomMinutes(typed)
    val focus = LocalFocusManager.current
    val start = {
        if (minutesTyped != null) {
            connection.sleepMinutes(minutesTyped)
            typed = ""
            focus.clearFocus()
        }
    }
    Panel {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SleepTimerLogic.PRESET_MINUTES.forEach { minutes ->
                SmallButton("$minutes min", on = state.sleepTotalMinutes == minutes, color = StudioColors.Cyan) { connection.sleepMinutes(minutes) }
            }
            SmallButton("Fim desta música", on = state.sleepMode == SleepTimerMode.END_OF_TRACK, color = StudioColors.Cyan) { connection.sleepEndOfTrack() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(
                typed,
                "Outro tempo (min)",
                Modifier.weight(1f),
                keyboard = KeyboardType.Number,
                error = typed.isNotEmpty() && minutesTyped == null,
                onDone = start,
            ) { text -> typed = text.filter(Char::isDigit).take(3) }
            SmallButton("Iniciar", enabled = minutesTyped != null, onClick = start)
        }
        Hint(
            "De ${SleepTimerLogic.MIN_CUSTOM_MINUTES} a ${SleepTimerLogic.MAX_CUSTOM_MINUTES} minutos. " +
                "O volume abaixa aos poucos nos últimos ${SleepTimerLogic.FADE_DURATION_SECONDS} s.",
        )
        if (state.sleepMode != SleepTimerMode.OFF) SmallButton("Desligar timer", icon = R.drawable.ic_close) { connection.cancelSleep() }
    }
}

/** N7.2: o fundo do Player. A janela é baixa e não escurece a tela, para ver cada fundo ao tocar nele. */
@Composable
internal fun VisualSheet(onDismiss: () -> Unit) {
    val visual = PlayerVisual.get(LocalContext.current)
    Sheet("Visual do Player", onDismiss, scrim = Color.Transparent, actions = {
        if (visual.isOn) SmallButton("Desligar tudo") { visual.turnOff() }
    }) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerBackground.entries.forEach { SmallButton(it.label, on = visual.background == it) { visual.choose(it) } }
            }
            Hint(visual.background.text)
            SwitchRow("Vinil girando", "A capa vira o selo de um disco, na velocidade do efeito", visual.vinyl) { visual.useVinyl(it) }
            SwitchRow("Fita VHS por cima", "Soma com qualquer fundo", visual.vhs) { visual.useVhs(it) }
            if (visual.isOn && !ValueAnimator.areAnimatorsEnabled()) Hint("As animações do Android estão desligadas, então o visual fica parado.")
        }
    }
}

@Composable
private fun SectionPanel(loop: LoopState, connection: PlayerConnection) {
    Panel {
        // cada ponto numa linha: digitar o tempo ou marcar com a música tocando
        for (point in LoopPoint.entries) {
            val start = point == LoopPoint.START
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TimeField(LoopRange.formatSectionPoint(loop, point), if (start) "Início" else "Fim", Modifier.weight(1f)) { connection.typeSection(point, it) }
                SmallButton(if (start) "Marcar início" else "Marcar fim") { connection.markSection(point) }
            }
        }
        if (loop.section == null) {
            Hint("Marque com a música tocando ou digite o tempo, como 1:05.")
        } else {
            SwitchRow("Repetir o trecho", null, loop.sectionActive) { connection.setSectionActive(it) }
            SmallButton("Apagar trecho", icon = R.drawable.ic_close) { connection.clearSection() }
        }
    }
}

/** Um tempo digitado: vale ao confirmar no teclado ou ao sair do campo; se não for um tempo, volta ao de antes. */
@Composable
private fun TimeField(value: String, label: String, modifier: Modifier, onCommit: (String) -> Unit) {
    var draft by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Field(
        draft,
        label,
        modifier.onFocusChanged {
            if (focused && !it.isFocused) {
                onCommit(draft)
                draft = value // se o tempo valeu, o novo chega logo do tocador
            }
            focused = it.isFocused
        },
        keyboard = KeyboardType.Decimal,
        onDone = { focus.clearFocus() },
    ) { text ->
        // o teclado de números não tem ":"; o ponto e a vírgula fazem o papel dele
        draft = text.map { if (it == '.' || it == ',') ':' else it }.filter { it.isDigit() || it == ':' }.joinToString("").take(8)
    }
}

// ---- peças das duas janelas ----

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun Sheet(
    title: String?,
    onDismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    scrim: Color = BottomSheetDefaults.ScrimColor,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // aberta pela metade, a música atual e os últimos botões ficavam escondidos
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StudioColors.Card,
        scrimColor = scrim,
    ) {
        DarkSystemBars()
        Column(
            Modifier
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // com a letra do sistema grande, os botões descem para a linha de baixo em vez de cortar o título
            if (title != null && !typingOnShortScreen()) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    color = StudioColors.Text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .semantics { heading() },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
            }
            content()
        }
    }
}

/** Com o celular deitado e o teclado aberto, o título e os botões de cima não deixavam lugar para o campo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun typingOnShortScreen() = LocalConfiguration.current.screenHeightDp < 480 && WindowInsets.isImeVisible

/** Uma janela é separada da tela e vem no tema claro: o relógio some no fundo escuro e a barra de botões fica branca. */
@Composable
internal fun DarkSystemBars() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(StudioColors.Bg, shape)
            .border(1.dp, StudioColors.Border, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Uma função com o estado dela embaixo. Com [expanded], a seta diz que ela abre ali mesmo; [color] = ligada. */
@Composable
internal fun OptionRow(icon: Int, title: String, status: String, color: Color? = null, expanded: Boolean? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(color?.copy(alpha = 0.12f) ?: StudioColors.Bg)
            .border(1.dp, color?.copy(alpha = 0.6f) ?: StudioColors.Border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (expanded != null) stateDescription = if (expanded) "aberto" else "fechado" }
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color ?: StudioColors.VioletLight, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(status, color = color ?: StudioColors.Muted, fontSize = 13.sp)
        }
        if (expanded != null) {
            Icon(painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more), contentDescription = null, tint = StudioColors.Muted)
        }
    }
}

@Composable
internal fun SwitchRow(title: String, status: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    // a linha inteira liga e desliga, não só a chavinha
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (status != null) Text(status, color = StudioColors.Muted, fontSize = 13.sp)
        }
        Switch(
            checked = on,
            onCheckedChange = null,
            // desligada, a cor padrão quase some no fundo escuro
            colors = SwitchDefaults.colors(
                checkedTrackColor = StudioColors.Violet,
                uncheckedThumbColor = StudioColors.Muted,
                uncheckedTrackColor = StudioColors.Border,
                uncheckedBorderColor = StudioColors.Muted,
            ),
        )
    }
}

@Composable
internal fun SmallButton(
    label: String,
    on: Boolean = false,
    color: Color = StudioColors.Violet,
    icon: Int? = null,
    enabled: Boolean = true,
    spoken: String? = null,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, if (on) color else StudioColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (on) color.copy(alpha = 0.18f) else Color.Transparent,
            contentColor = StudioColors.Text,
            disabledContentColor = StudioColors.Text.copy(alpha = 0.4f),
        ),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics {
                if (on) selected = true
                if (spoken != null) contentDescription = spoken
            },
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = StudioColors.VioletLight, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Field(
    value: String,
    label: String,
    modifier: Modifier,
    keyboard: KeyboardType,
    error: Boolean = false,
    onDone: () -> Unit,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        isError = error,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = fieldColors(),
        modifier = modifier,
    )
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = StudioColors.Text,
    unfocusedTextColor = StudioColors.Text,
    focusedBorderColor = StudioColors.Violet,
    unfocusedBorderColor = StudioColors.Border,
    focusedLabelColor = StudioColors.VioletLight,
    unfocusedLabelColor = StudioColors.Muted,
    focusedPlaceholderColor = StudioColors.Muted,
    unfocusedPlaceholderColor = StudioColors.Muted,
    focusedLeadingIconColor = StudioColors.VioletLight,
    unfocusedLeadingIconColor = StudioColors.Muted,
    focusedTrailingIconColor = StudioColors.Muted,
    unfocusedTrailingIconColor = StudioColors.Muted,
    cursorColor = StudioColors.VioletLight,
)

@Composable
internal fun Hint(text: String) = Text(text, color = StudioColors.Muted, fontSize = 13.sp)
