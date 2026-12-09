package com.prismtv.launcher.companion

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import org.json.JSONObject

/** How a text box is described to the phone page, so the phone opens the right keyboard for it. */
object CompanionFields {
    fun kind(type: Int): String {
        val cls = type and InputType.TYPE_MASK_CLASS
        val v = type and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_NUMBER -> if (v == InputType.TYPE_NUMBER_VARIATION_PASSWORD) "pin" else "number"
            InputType.TYPE_CLASS_PHONE -> "phone"
            InputType.TYPE_CLASS_DATETIME -> "number"
            InputType.TYPE_CLASS_TEXT -> when (v) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> "password"
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> "email"
                InputType.TYPE_TEXT_VARIATION_URI -> "url"
                InputType.TYPE_TEXT_VARIATION_PERSON_NAME -> "name"
                else -> if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) "multiline" else "text"
            }
            else -> "text"
        }
    }

    fun secret(kind: String) = kind == "password" || kind == "pin"

    /** The box's return key: its id for the phone's keyboard, and the words on the page's button. */
    fun action(ei: EditorInfo?): Pair<String, String> {
        val options = ei?.imeOptions ?: return "enter" to "Return"
        if ((ei.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 && options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return "enter" to "Return"
        val id = when (options and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "go"
            EditorInfo.IME_ACTION_SEARCH -> "search"
            EditorInfo.IME_ACTION_SEND -> "send"
            EditorInfo.IME_ACTION_NEXT -> "next"
            EditorInfo.IME_ACTION_DONE -> "done"
            EditorInfo.IME_ACTION_PREVIOUS -> "previous"
            else -> "enter"
        }
        val label = ei.actionLabel?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (id == "enter") "Return" else id.replaceFirstChar { it.uppercase() }
        return id to label
    }

    private val labels = HashMap<String, String>()

    fun appLabel(ctx: Context, pkg: String?): String? {
        if (pkg.isNullOrEmpty()) return null
        if (pkg == ctx.packageName) return "Prism TV Launcher"
        synchronized(labels) { labels[pkg]?.let { return it } }
        val label = runCatching {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull() ?: return null
        synchronized(labels) { labels[pkg] = label }
        return label
    }

    /** Replaces everything in the box with [text], as typing it would (an append or a delete when it's just that). */
    fun replaceAll(ic: InputConnection, text: String): Boolean {
        val et = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 8000 }, 0)
        ic.beginBatchEdit()
        try {
            if (et?.text != null && et.startOffset == 0) {
                val old = et.text.toString()
                if (old == text) return true
                val caretAtEnd = et.selectionStart == et.selectionEnd && et.selectionEnd == old.length
                when {
                    caretAtEnd && text.startsWith(old) -> ic.commitText(text.substring(old.length), 1)
                    caretAtEnd && old.startsWith(text) -> ic.deleteSurroundingText(old.length - text.length, 0)
                    else -> {
                        ic.setSelection(0, old.length)
                        ic.commitText(text, 1)
                    }
                }
            } else {
                // Boxes that don't hand over their text (some web pages): work around the cursor.
                val before = ic.getTextBeforeCursor(8000, 0)?.toString().orEmpty()
                val after = ic.getTextAfterCursor(8000, 0)?.toString().orEmpty()
                val selected = ic.getSelectedText(0)?.toString().orEmpty()
                if (before + selected + after == text) return true
                when {
                    selected.isEmpty() && after.isEmpty() && text.startsWith(before) -> ic.commitText(text.substring(before.length), 1)
                    selected.isEmpty() && after.isEmpty() && before.startsWith(text) -> ic.deleteSurroundingText(before.length - text.length, 0)
                    else -> {
                        if (selected.isNotEmpty()) ic.commitText("", 1)
                        ic.deleteSurroundingText(before.length, after.length)
                        ic.commitText(text, 1)
                    }
                }
            }
            return true
        } finally {
            ic.endBatchEdit()
        }
    }

    fun currentText(ic: InputConnection): String {
        val et = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 8000 }, 0)
        if (et?.text != null && et.startOffset == 0) return et.text.toString()
        return ic.getTextBeforeCursor(8000, 0)?.toString().orEmpty() + ic.getSelectedText(0)?.toString().orEmpty() +
            ic.getTextAfterCursor(8000, 0)?.toString().orEmpty()
    }
}

/** Prism Keyboard's text box, in any app. */
class ImeTarget(
    private val service: InputMethodService,
    val editor: EditorInfo?,
    private val doAction: () -> Unit,
    reuseId: Int? = null,
) : PhoneCompanion.TextTarget {
    override val id: Int = reuseId ?: PhoneCompanion.newFieldId()
    private val kind = CompanionFields.kind(editor?.inputType ?: InputType.TYPE_CLASS_TEXT)

    /** The same box again (the app restarted its input): keeps its id so typing carries on. */
    fun sameBox(other: EditorInfo?): Boolean =
        other != null && editor != null && other.packageName == editor.packageName && other.inputType == editor.inputType &&
            other.fieldId == editor.fieldId && other.fieldName == editor.fieldName

    override fun info(): JSONObject {
        val (action, label) = CompanionFields.action(editor)
        val secret = CompanionFields.secret(kind)
        val o = JSONObject()
            .put("app", CompanionFields.appLabel(service, editor?.packageName))
            .put("label", editor?.label?.toString()?.takeIf { it.isNotBlank() } ?: editor?.hintText?.toString()?.takeIf { it.isNotBlank() && it.length <= 40 })
            .put("hint", editor?.hintText?.toString().orEmpty().take(80))
            .put("kind", kind)
            .put("action", action)
            .put("actionLabel", label)
            .put("via", "keyboard")
        // A password never leaves the TV; the phone only replaces it.
        if (!secret) service.currentInputConnection?.let { o.put("text", CompanionFields.currentText(it).take(4000)) }
        return o
    }

    override fun setText(text: String): Boolean {
        val ic = service.currentInputConnection ?: return false
        return CompanionFields.replaceAll(ic, text)
    }

    override fun action(): Boolean {
        if (service.currentInputConnection == null) return false
        doAction()
        return true
    }
}

/**
 * GitHub edition, with another keyboard than Prism's: the text box that has focus, through Power & Home
 * Button (only looked for while a phone is connected, and only that one box is read).
 */
class A11yTarget(private val service: AccessibilityService, private val node: AccessibilityNodeInfo) : PhoneCompanion.TextTarget {
    override val id: Int = PhoneCompanion.newFieldId()

    fun same(other: AccessibilityNodeInfo): Boolean = other == node

    private fun fresh(): AccessibilityNodeInfo? =
        service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it == node && it.isEditable }

    override fun info(): JSONObject {
        val n = fresh() ?: node
        val kind = if (n.isPassword) "password" else CompanionFields.kind(n.inputType)
        val hint = if (Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null
        val showingHint = Build.VERSION.SDK_INT >= 26 && n.isShowingHintText
        val o = JSONObject()
            .put("app", CompanionFields.appLabel(service, n.packageName?.toString()))
            .put("label", hint?.takeIf { it.isNotBlank() && it.length <= 40 } ?: n.contentDescription?.toString()?.takeIf { it.length <= 40 })
            .put("hint", hint.orEmpty().take(80))
            .put("kind", kind)
            .put("action", if (Build.VERSION.SDK_INT >= 30) "done" else "enter")
            .put("actionLabel", "Done")
            .put("via", "accessibility")
        if (!CompanionFields.secret(kind)) o.put("text", if (showingHint) "" else n.text?.toString().orEmpty().take(4000))
        return o
    }

    override fun setText(text: String): Boolean {
        val n = fresh() ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, text.length)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length)
        })
        return true
    }

    override fun action(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val n = fresh() ?: return false
        return n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }
}
