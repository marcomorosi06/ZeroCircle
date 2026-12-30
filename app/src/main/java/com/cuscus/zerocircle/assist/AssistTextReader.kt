package com.cuscus.zerocircle.assist

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View

/**
 * Extracts visible text from the structure that the system provides.
 *
 * The structure comes from another app and is untrusted, so depth, node count and
 * text length are limited. Password fields are always skipped.
 */
internal object AssistTextReader {
    private const val MAX_DEPTH = 100
    private const val MAX_NODES = 5_000
    private const val MAX_TEXT_LENGTH = 20_000
    private const val MAX_LINES = 2_000

    fun read(structure: AssistStructure): AppText {
        val blocks = mutableListOf<TextBlock>()
        val budget = Budget(MAX_NODES)
        var isProtected = false
        for (index in 0 until structure.windowNodeCount) {
            val window = structure.getWindowNodeAt(index)
            val root = window.rootViewNode ?: continue
            // Android blocks the whole window when the app asked to keep it secret.
            if (root.isAssistBlocked) isProtected = true
            visit(root, window.left, window.top, 0, budget, blocks)
        }
        return AppText(blocks, isProtected)
    }

    private class Budget(var nodes: Int)

    private fun visit(
        node: AssistStructure.ViewNode,
        parentLeft: Int,
        parentTop: Int,
        depth: Int,
        budget: Budget,
        blocks: MutableList<TextBlock>
    ) {
        if (depth > MAX_DEPTH || budget.nodes <= 0) return
        budget.nodes--
        if (node.visibility != View.VISIBLE || node.isAssistBlocked) return

        val left = parentLeft + node.left
        val top = parentTop + node.top
        val text = node.text
        if (!text.isNullOrBlank() && !isPassword(node.inputType)) {
            val box = Box(
                left = left.toFloat(),
                top = top.toFloat(),
                right = (left + node.width).toFloat(),
                bottom = (top + node.height).toFloat()
            )
            val lines = node.textLineCharOffsets?.take(MAX_LINES).orEmpty()
            blocks += TextBlock(text.take(MAX_TEXT_LENGTH).toString(), box, lines)
        }
        for (index in 0 until node.childCount) {
            val child = node.getChildAt(index) ?: continue
            visit(child, left - node.scrollX, top - node.scrollY, depth + 1, budget, blocks)
        }
    }

    private fun isPassword(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD

            InputType.TYPE_CLASS_NUMBER ->
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD

            else -> false
        }
    }
}
