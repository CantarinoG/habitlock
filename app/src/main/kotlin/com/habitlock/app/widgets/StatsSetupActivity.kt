package com.habitlock.app.widgets

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import com.habitlock.app.container
import com.habitlock.app.data.Snapshot
import com.habitlock.app.ui.Badge
import com.habitlock.app.ui.Colors
import com.habitlock.app.ui.HabitlockTheme
import com.habitlock.app.ui.Hairline
import com.habitlock.app.ui.Header
import com.habitlock.app.ui.Muted
import com.habitlock.app.ui.StatusMark
import com.habitlock.core.model.Status
import kotlinx.coroutines.launch

/** Asks which category a stats widget is about, when it is placed and when it is changed later. */
class StatsSetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Leaving without a choice tells the launcher not to place it.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val id = GlanceAppWidgetManager(this).getGlanceIdBy(widget)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            HabitlockTheme {
                val data by produceState<Snapshot?>(null) { container.habits.data.collect { value = it } }
                val current by produceState<String?>(null) {
                    value = getAppWidgetState(this@StatsSetupActivity, PreferencesGlanceStateDefinition, id)[StatsWidget.CATEGORY]
                }
                var saving by remember { mutableStateOf(false) }
                fun choose(category: String) {
                    if (saving) return
                    saving = true
                    lifecycleScope.launch {
                        updateAppWidgetState(this@StatsSetupActivity, id) { it[StatsWidget.CATEGORY] = category; it[StatsWidget.SPAN] = 0 }
                        StatsWidget().update(this@StatsSetupActivity, id)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
                        finish()
                    }
                }
                Box(Modifier.fillMaxSize().background(Colors.Black)) {
                    LazyColumn(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 22.dp)) {
                        item {
                            Header("Which category?", ::finish)
                            if (data?.roots?.isEmpty() == true) Muted("There are no categories yet. Open Habitlock to sign in or add one.")
                        }
                        items(data?.roots.orEmpty(), { it.id }) { category ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 66.dp).clickable(role = Role.RadioButton) { choose(category.id) }
                                    .semantics { selected = category.id == current },
                                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Badge(category)
                                Text(category.name, Modifier.weight(1f))
                                if (category.id == current) StatusMark(Status.Done)
                            }
                            Hairline()
                        }
                    }
                }
            }
        }
    }
}
