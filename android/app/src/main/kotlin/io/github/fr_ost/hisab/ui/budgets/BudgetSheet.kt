package io.github.fr_ost.hisab.ui.budgets

import io.github.fr_ost.hisab.core.ExpenseScope
import androidx.compose.runtime.Composable
import io.github.fr_ost.hisab.ui.kit.HSheet

@Composable
fun BudgetSheet(scope: ExpenseScope, month: String, onClose: () -> Unit) = HSheet("BudgetSheet", onClose) { }
