package com.bakir.makhzan.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakir.makhzan.R
import com.bakir.makhzan.UsersUi
import com.bakir.makhzan.presentation.UserItem
import com.bakir.makhzan.ui.components.EmptyState
import com.bakir.makhzan.ui.components.Ic
import com.bakir.makhzan.ui.components.Pill
import com.bakir.makhzan.ui.components.ProductAvatar
import com.bakir.makhzan.ui.components.RoundIconButton
import com.bakir.makhzan.ui.components.ScreenHeader
import com.bakir.makhzan.ui.components.SurfaceCard
import com.bakir.makhzan.ui.theme.Mk
import com.bakir.makhzan.ui.theme.Ph

class UsersActions(
    val onBack: () -> Unit,
    val onNew: () -> Unit,
    val onRefresh: () -> Unit,
    val onEdit: (UserItem) -> Unit,
    val onPassword: (UserItem) -> Unit,
    val onToggle: (UserItem) -> Unit,
)

// ================================================================== إدارة المستخدمين (للمدير)
@Composable
fun UsersScreen(ui: UsersUi, actions: UsersActions, modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState()) {
    val c = Mk.c
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("المستخدمون", "مديرو نسخة العرض المحلية", Modifier.statusBarsPadding(), onBack = actions.onBack) {
                RoundIconButton(Ph.ArrowsClockwise, "تحديث", actions.onRefresh)
            }
        }
        ui.error?.let {
            item {
                Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.negSoft).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Ph.WarningCircle, size = 20.dp, tint = c.neg)
                    Text(it, Modifier.padding(start = 10.dp), color = c.ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (ui.loaded && ui.items.isEmpty()) item { SurfaceCard(Modifier.padding(horizontal = 18.dp)) { EmptyState(Ph.UsersFill, "لا مستخدمين", "أنشئ مشرفاً أو مديراً ثانياً.") } }
        items(ui.items, key = { it.model.id }) { u -> UserCard(u, Modifier.padding(horizontal = 18.dp)) }
    }
}

@Composable
private fun UserCard(u: UserItem, modifier: Modifier) {
    val c = Mk.c
    SurfaceCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val portrait = managerPortrait(u.model.id)
                if (portrait != null) {
                    Image(painterResource(portrait), contentDescription = "صورة ${u.name}",
                        modifier = Modifier.size(52.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                } else {
                    ProductAvatar(u.initial, if (u.isManager) "#4f46e5" else "#0f766e", size = 48.dp)
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(u.name, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Pill(if (u.isManager) "مدير" else u.presetText, if (u.isManager) c.purchase else c.inkSoft, if (u.isManager) c.purchaseSoft else c.surfaceAlt)
                    }
                    Text(u.login, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1)
                    Text(listOf(u.lastSeen, u.devicesText).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = c.inkFaint)
                }
                Pill(u.statusText, if (u.active) c.sale else c.neg, if (u.active) c.saleSoft else c.negSoft, dot = true)
            }
        }
    }
}

// صور العرض الخيالية مرتبطة بمعرّف الحساب، وليس بترتيب القائمة أو الاسم.
internal fun managerPortrait(id: String): Int? = when (id) {
    "manager0" -> R.drawable.manager0
    "manager1" -> R.drawable.manager1
    "manager2" -> R.drawable.manager2
    "manager3" -> R.drawable.manager3
    "manager4" -> R.drawable.manager4
    else -> null
}
