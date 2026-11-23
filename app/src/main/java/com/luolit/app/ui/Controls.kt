package com.luolit.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.neoInset
import com.luolit.app.ui.theme.neoRaised
import kotlinx.coroutines.flow.firstOrNull

/* ------------------------------------------------------------------ */
/* 按钮                                                                */
/* ------------------------------------------------------------------ */

/**
 * 按钮语气。只影响配色，不影响尺寸。
 *
 *  - [Solid]：一步到位的主操作（登录、保存、生成二维码），整块实色；
 *  - [Neutral]：次要操作（取消、关闭、刷新），浅底色 + 细描边；
 *  - [Danger]：会丢数据的操作（退出登录、解绑、删除），红底红字。
 */
enum class ButtonTone { Solid, Neutral, Danger }

/**
 * 带底色的按钮，全 App 只用这一个。
 *
 * 之前混用了四套：TextButton 只有一行字，摆在卡片里像说明文字，看不出能点；
 * OutlinedButton 只有描边没有底色，和旁边的输入框分不清；Button 是实心药丸；
 * 还有几处自己拿 Box + background 拼的。同一个 App 里「按钮」长四种样子，
 * 点下去的反应也不一致。这里统一成：有底色 + 有描边 + 最小高度 36dp（够点）。
 */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: ButtonTone = ButtonTone.Neutral,
    enabled: Boolean = true,
    leading: ImageVector? = null,
) {
    // 拟态里按钮不再靠"底色 + 描边"分主次，而是靠**面的颜色**和影子的深浅：
    // 主操作 = 有色凸面，次操作 = 无色凸面，危险 = 淡红凸面。
    // 描边在拟态里是多余的：影子已经说清边界了，再加一圈线就像贴了张带框的纸。
    val scheme = MaterialTheme.colorScheme
    val face: Color?
    val fg: Color
    when {
        // 禁用态整体压淡：面退回本色、影子收到 2dp，比灰底灰字更"按不动"
        !enabled -> {
            face = null
            fg = scheme.onSurfaceVariant
        }
        tone == ButtonTone.Solid -> {
            face = scheme.primary
            fg = scheme.onPrimary
        }
        tone == ButtonTone.Danger -> {
            face = lerp(scheme.surface, scheme.error, 0.16f)
            fg = scheme.error
        }
        else -> {
            face = null
            fg = scheme.onSurface
        }
    }

    Row(
        modifier = modifier
            .heightIn(min = Dim.controlMinHeight)
            .neoRaised(
                shape = Dim.innerShape,
                depth = if (enabled) 4.dp else 2.dp,
                strength = if (enabled) 1f else 0.45f,
                face = face,
            )
            .hapticClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Dim.controlPadH, vertical = Dim.controlPadV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, modifier = Modifier.size(16.dp), tint = fg)
            Spacer(Modifier.width(Dim.sm))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * 方形图标按钮：只放一个箭头，用来挪顺序。
 *
 * 和 [ActionButton] 同一套底/边/圆角，只是不带文字、尺寸收到 32dp —— 一行里要并排
 * 两个（上移、下移），用带文字的按钮会把页面名挤成省略号。
 */
@Composable
fun StepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(32.dp)
            .neoRaised(
                shape = RoundedCornerShape(10.dp),
                depth = 3.dp,
                strength = if (enabled) 1f else 0.4f,
            )
            .hapticClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(18.dp),
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            },
        )
    }
}

/* ------------------------------------------------------------------ */
/* 输入框                                                              */
/* ------------------------------------------------------------------ */

/**
 * 输入框的配色：**不要描边**。
 *
 * M3 的 `OutlinedTextField` 默认用 `outline` 画一圈 1dp，那一圈在拟态里是最扎眼的东西 ——
 * 卡片已经用影子说清边界了，输入框却还顶着一道 Material 的描边，像是从别的 App 里抠来的。
 * 这里把未聚焦的边框和容器全设成透明，凹陷的槽由 [NeoField] 的 `neoInset` 画；
 * 聚焦时才留一圈淡主色，作为"光标在哪"的提示。
 */
@Composable
fun neoFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    errorContainerColor = Color.Transparent,
    unfocusedBorderColor = Color.Transparent,
    disabledBorderColor = Color.Transparent,
    focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * 全 App 唯一的输入框。
 *
 * 和 `ActionButton` 同一个道理：输入框在五个页面各写一遍 `OutlinedTextField`，
 * 参数迟早会长歪（有的 4dp 圆角、有的 16dp；有的带描边、有的不带）。
 * 这里只保留本项目真正用到的参数，样式（凹槽 + 无描边 + 统一圆角）由组件自己决定。
 */
@Composable
fun NeoField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    shape: Shape = Dim.innerShape,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.neoInset(shape = shape, depth = 4.dp),
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = singleLine,
        enabled = enabled,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        shape = shape,
        colors = neoFieldColors(),
    )
}

/* ------------------------------------------------------------------ */
/* 下拉选择                                                            */
/* ------------------------------------------------------------------ */

/**
 * 下拉框里的一项。
 *
 * [detail] 是第二行的补充信息（学期全名、日期范围），[badge] 是右侧的小标（本周），
 * [swatch] 是主题选择用的色点。三者都可空，空着就不占位。
 */
data class SelectOption(
    val key: String,
    val title: String,
    val detail: String? = null,
    val badge: String? = null,
    val swatch: Color? = null,
)

/**
 * 下拉选择框：一整块带底色的区域，主体是当前值，右侧一个向下的箭头。
 *
 * 取代了原来的「左右箭头」（一次挪一格，翻到第 15 周要点 13 下）和横向滑动的胶囊条
 * （学期一多就要左右滑，滑到哪个点哪个全凭手感）。下拉点开就是全部选项，
 * 一眼看到底、一步跳到目标。
 *
 * [caption] 是第二行的补充信息（日期范围、课时数），没有就不占高度。
 */
@Composable
fun SelectField(
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    caption: String? = null,
    badge: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    // 输入类 = 凹面。凸起的是"能按的"，凹下的是"能填的 / 能选的"，
    // 这一条比任何图标都直观。
    Row(
        modifier = modifier
            .neoInset(shape = Dim.innerShape, depth = 4.dp)
            .hapticClickable(enabled = enabled, onClick = onClick)
            // 与 ActionButton 同一套内边距：并排放（设置页「立即刷新」挨着字段）时高度一致
            .padding(
                start = Dim.controlPadH,
                end = Dim.controlPadH,
                top = Dim.controlPadV,
                bottom = Dim.controlPadV,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge != null) {
                    Spacer(Modifier.width(Dim.sm))
                    badge()
                }
            }
            if (!caption.isNullOrBlank()) {
                Spacer(Modifier.height(Dim.hair))
                Text(
                    caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(Dim.md))
        Icon(
            Icons.Filled.ExpandMore,
            contentDescription = "展开选择",
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 通用下拉：锚点 [SelectField] + 同一块菜单面板。
 *
 * 课表周次、考试学期、成绩学期、设置里的每一项都走这里，所以三处的「长什么样」
 * 「点开什么反应」只有一份代码：同样的圆角/描边/宽度、选中项高亮加对号、
 * 打开时自动把选中项滚进视野。之前周次用 Dialog、学期用 DropdownMenu，
 * 同样的操作在两页长得不一样，用户要重新学一遍。
 *
 * 菜单宽度跟着锚点走（至少 [minMenuWidth]）：固定宽度的菜单在窄屏下会比输入框窄，
 * 看起来像两个不相干的控件。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownSelect(
    options: List<SelectOption>,
    selectedKey: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    summary: String? = null,
    minMenuWidth: Dp = 220.dp,
    maxMenuHeight: Dp = 400.dp,
) {
    var open by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableStateOf(0.dp) }
    // 行高靠实测而不是估算：有没有第二行 detail、字号档位是多少，都会改变行高，
    // 估出来的数字滚起来总是差几行（改之前点开周次，选中项正好被裁在菜单顶边）。
    var rowHeight by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val scroll = rememberScrollState()

    val current = options.firstOrNull { it.key == selectedKey }

    // 打开时把选中项滚到菜单顶部：周次有 20 项，菜单一次只放得下七八行，
    // 不滚的话每次都要自己往下找「我在第几周」。
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        val index = options.indexOfFirst { it.key == selectedKey }
        if (index <= 0) return@LaunchedEffect
        // 两个值都要等首帧测量完成：行高没测出来、或者 maxValue 还是 0 时，
        // scrollTo 会被夹成 0 —— 等于没滚
        val h = snapshotFlow { rowHeight }.firstOrNull { it > 0 } ?: return@LaunchedEffect
        val max = snapshotFlow { scroll.maxValue }.firstOrNull { it > 0 } ?: return@LaunchedEffect
        scroll.scrollTo((index * h).coerceAtMost(max))
    }

    // 角标是 composable，只能在这里先包成插槽；null 表示不占位
    val badgeText = current?.badge
    val badgeSlot: (@Composable () -> Unit)? = if (badgeText != null) {
        { Pill(badgeText, MaterialTheme.colorScheme.primary) }
    } else {
        null
    }

    Box(modifier.onSizeChanged { anchorWidth = with(density) { it.width.toDp() } }) {
        SelectField(
            value = current?.title ?: placeholder,
            caption = current?.detail ?: summary,
            badge = badgeSlot,
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth(),
        )
        // 菜单的底、圆角、描边都跟卡片对齐：默认那套是「浮在白面上」的窄面板，
        // 在这个满屏是卡片、几乎不用阴影的界面里看着像贴了张便签
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = Dim.cardShape,
            containerColor = MaterialTheme.colorScheme.surface,
            // 浮层是唯一保留系统投影的地方：它真的悬在整页之上，
            // 而拟态影子画不出这块面板自己的边（那需要用差集，会在圆角外留楔子）。
            border = null,
            tonalElevation = 0.dp,
            shadowElevation = 12.dp,
            scrollState = scroll,
            // 留一道缝（Dim.popoverGap）：菜单有边框和投影，贴着锚点会像输入框被拉长成两截；
            // 缝也不能太大，否则「点开的是哪个框」要靠眼睛找
            offset = DpOffset(x = 0.dp, y = Dim.popoverGap),
            modifier = Modifier
                .width(anchorWidth.coerceAtLeast(minMenuWidth))
                .heightIn(max = maxMenuHeight),
        ) {
            options.forEachIndexed { index, option ->
                MenuRow(
                    option = option,
                    selected = option.key == selectedKey,
                    modifier = if (index == 0) {
                        Modifier.onGloballyPositioned { if (rowHeight == 0) rowHeight = it.size.height }
                    } else {
                        Modifier
                    },
                ) {
                    open = false
                    onPick(option.key)
                }
            }
        }
    }
}

/** 菜单里的一行：标题 + 可选副行 + 可选角标，选中项整行淡主色并带对号。 */
@Composable
private fun MenuRow(
    option: SelectOption,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
            )
            .hapticClickable(onClick = onClick)
            .padding(horizontal = Dim.controlPadH, vertical = Dim.controlPadV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        option.swatch?.let { dot ->
            Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(Dim.md))
        }
        Column(Modifier.weight(1f)) {
            Text(
                option.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!option.detail.isNullOrBlank()) {
                Text(
                    option.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        option.badge?.let { text ->
            Spacer(Modifier.width(Dim.md))
            Pill(text, MaterialTheme.colorScheme.primary)
        }
        if (selected) {
            Spacer(Modifier.width(Dim.md))
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * 学期选择器（下拉版）。
 *
 * @param includeAll 是否带「全部学期」。成绩页与考试页用它表示「不限学期」；
 *   考试编辑表单里必须选定一个学期，所以传 false。
 */
@Composable
fun TermSelect(
    terms: List<String>,
    selected: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    includeAll: Boolean = true,
    allLabel: String = "全部学期",
) {
    val options = buildList {
        if (includeAll) {
            add(
                SelectOption(
                    key = "",
                    title = allLabel,
                    detail = if (terms.size > 1) "共 ${terms.size} 个学期" else null,
                ),
            )
        }
        terms.forEach { code ->
            add(
                SelectOption(
                    key = code,
                    title = termChipLabel(code),
                    detail = termDisplay(code),
                ),
            )
        }
    }
    DropdownSelect(
        options = options,
        selectedKey = selected,
        onPick = onPick,
        modifier = modifier,
        placeholder = if (includeAll) allLabel else "选择学期",
        summary = if (terms.size > 1) "共 ${terms.size} 个学期" else null,
    )
}
