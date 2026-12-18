package com.jwchoi.rotakey.autofill

import android.app.assist.AssistStructure
import android.view.View
import android.view.autofill.AutofillId

/** 다른 앱/웹 화면 구조에서 자동완성에 필요한 정보만 뽑는다(값은 저장 요청 때만 읽음). */
class ParsedStructure(
    val packageName: String,
    val webDomain: String?,
    val fields: List<FieldInfo<AutofillId>>,
) {
    val form: ParsedForm<AutofillId>? = FormClassifier.classify(fields)
}

object StructureParser {
    fun parse(structure: AssistStructure, readValues: Boolean = false): ParsedStructure {
        val fields = mutableListOf<FieldInfo<AutofillId>>()
        var webDomain: String? = null
        for (i in 0 until structure.windowNodeCount) {
            val root = structure.getWindowNodeAt(i).rootViewNode
            walk(root, fields, readValues) { d -> if (webDomain == null && !d.isNullOrBlank()) webDomain = d }
        }
        val pkg = structure.activityComponent?.packageName.orEmpty()
        return ParsedStructure(pkg, webDomain, fields)
    }

    private fun walk(
        node: AssistStructure.ViewNode,
        out: MutableList<FieldInfo<AutofillId>>,
        readValues: Boolean,
        onDomain: (String?) -> Unit,
    ) {
        onDomain(node.webDomain)
        if (node.visibility != View.VISIBLE) return
        val id = node.autofillId
        if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT && isEditableCandidate(node)) {
            val attrs = node.htmlInfo?.attributes.orEmpty().associate { (it.first ?: "").lowercase() to (it.second ?: "") }
            out += FieldInfo(
                id = id,
                autofillHints = node.autofillHints?.toList().orEmpty(),
                htmlType = attrs["type"],
                htmlAutocomplete = attrs["autocomplete"],
                inputType = node.inputType,
                idEntry = listOfNotNull(node.idEntry, attrs["name"], attrs["id"]).joinToString(" "),
                hintText = node.hint,
                value = if (readValues) node.autofillValue?.takeIf { it.isText }?.textValue?.toString() else null,
            )
        }
        for (c in 0 until node.childCount) walk(node.getChildAt(c), out, readValues, onDomain)
    }

    private fun isEditableCandidate(node: AssistStructure.ViewNode): Boolean {
        val tag = node.htmlInfo?.tag?.lowercase()
        if (tag != null) {
            if (tag != "input") return false
            val type = node.htmlInfo?.attributes?.firstOrNull { it.first.equals("type", true) }?.second?.lowercase()
            return type == null || type in setOf("text", "email", "password", "tel", "number", "")
        }
        return node.className?.contains("EditText") == true || node.inputType != 0 || !node.autofillHints.isNullOrEmpty()
    }
}
