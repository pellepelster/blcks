package io.pelle.sak.grocery

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import io.pelle.sak.core.SakActivity
import io.pelle.sak.grocery.ui.GroceryApp

// the one activity
class MainActivity : SakActivity() {
    private val viewModel: GroceryViewModel by viewModels()

    override val sakViewModel get() = viewModel

    override val appName = R.string.grocery_app_name

    @Composable
    override fun Content() = GroceryApp(viewModel.model)
}
