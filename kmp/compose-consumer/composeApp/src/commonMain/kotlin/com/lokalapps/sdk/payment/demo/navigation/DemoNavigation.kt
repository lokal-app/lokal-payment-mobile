package com.lokalapps.sdk.payment.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay

internal sealed interface DemoRoute : NavKey {
    data object Console : DemoRoute
    data object TestData : DemoRoute
    data class Editor(val itemKey: String) : DemoRoute
}

private const val CONSOLE_ROUTE = "console"
private const val TEST_DATA_ROUTE = "test-data"
private const val EDITOR_ROUTE_PREFIX = "editor:"

private val demoBackStackSaver = listSaver<SnapshotStateList<DemoRoute>, String>(
    save = { stack ->
        stack.map { route ->
            when (route) {
                DemoRoute.Console -> CONSOLE_ROUTE
                DemoRoute.TestData -> TEST_DATA_ROUTE
                is DemoRoute.Editor -> "$EDITOR_ROUTE_PREFIX${route.itemKey}"
            }
        }
    },
    restore = { savedRoutes ->
        savedRoutes.mapTo(mutableStateListOf()) { savedRoute ->
            when {
                savedRoute == CONSOLE_ROUTE -> DemoRoute.Console
                savedRoute == TEST_DATA_ROUTE -> DemoRoute.TestData
                savedRoute.startsWith(EDITOR_ROUTE_PREFIX) ->
                    DemoRoute.Editor(savedRoute.removePrefix(EDITOR_ROUTE_PREFIX))
                else -> DemoRoute.Console
            }
        }
    },
)

@Composable
internal fun DemoNavigation(state: PaymentConsoleState) {
    val backStack = rememberSaveable(saver = demoBackStackSaver) {
        mutableStateListOf<DemoRoute>(DemoRoute.Console)
    }
    var editorKeyboardVisible by remember { mutableStateOf(false) }
    var dismissEditorKeyboardRequest by remember { mutableIntStateOf(0) }

    fun navigate(route: DemoRoute) {
        if (backStack.lastOrNull() != route) backStack += route
    }

    fun popRoute() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun handleBack() {
        if (backStack.lastOrNull() is DemoRoute.Editor && editorKeyboardVisible) {
            editorKeyboardVisible = false
            dismissEditorKeyboardRequest++
        } else {
            popRoute()
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = ::handleBack,
        entryProvider = entryProvider {
            entry<DemoRoute.Console> {
                PaymentConsoleScreen(
                    state = state,
                    onOpenTestData = { navigate(DemoRoute.TestData) },
                    onEditGateway = { navigate(DemoRoute.Editor(paymentOrderKey(it))) },
                )
            }
            entry<DemoRoute.TestData> {
                TestDataListScreen(
                    items = state.testDataItems,
                    modifiedCount = state.modifiedTestDataCount,
                    onBack = ::handleBack,
                    onEdit = { navigate(DemoRoute.Editor(it)) },
                    onResetAll = state::resetAllTestData,
                )
            }
            entry<DemoRoute.Editor> { route ->
                state.testDataItems.firstOrNull { it.key == route.itemKey }?.let { item ->
                    TestDataEditorScreen(
                        item = item,
                        dismissKeyboardRequest = dismissEditorKeyboardRequest,
                        onKeyboardVisibilityChanged = { editorKeyboardVisible = it },
                        onBack = ::handleBack,
                        onSave = {
                            state.saveTestData(item, it)
                            popRoute()
                        },
                    )
                }
            }
        },
    )
}
