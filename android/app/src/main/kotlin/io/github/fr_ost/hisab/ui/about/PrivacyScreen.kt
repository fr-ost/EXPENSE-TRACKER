package io.github.fr_ost.hisab.ui.about

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.github.fr_ost.hisab.ui.Page
import io.github.fr_ost.hisab.ui.kit.HSheet

@Composable
fun PrivacyScreen() = Page("Privacy") { item { PrivacyText() } }

/** The same text over whatever is open (the explanation before SMS is read). */
@Composable
fun PrivacySheet(onClose: () -> Unit) = HSheet("Privacy", onClose) { PrivacyText() }

@Composable
fun PrivacyText() = Text("Privacy")
