package com.example.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged

@Stable
class TextInputFocusTracker {
  private var focusedTokens by mutableStateOf<Set<Any>>(emptySet())

  val isAnyTextFieldFocused: Boolean
    get() = focusedTokens.isNotEmpty()

  fun setFocused(
    token: Any,
    focused: Boolean,
  ) {
    focusedTokens =
      if (focused) {
        focusedTokens + token
      } else {
        focusedTokens - token
      }
  }
}

val LocalTextInputFocusTracker = compositionLocalOf<TextInputFocusTracker?> { null }

@Composable
fun Modifier.trackTextInputFocus(): Modifier =
  composed {
    val tracker = LocalTextInputFocusTracker.current
    val token = remember { Any() }
    DisposableEffect(tracker, token) {
      onDispose {
        tracker?.setFocused(token, false)
      }
    }
    this.onFocusChanged { focusState ->
      tracker?.setFocused(token, focusState.isFocused || focusState.hasFocus)
    }
  }
