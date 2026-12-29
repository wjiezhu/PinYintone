package joy.pinyintone.core.research

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.bool
import joy.pinyintone.core.json.i
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str

/**
 * 问卷表单定义（字典 §10 末）。对应 Swift `SurveyForm.swift`。
 *
 * 题目定义是随包发布的**只读** JSON（与 iOS 共用 `PinYintone/Resources/Surveys/` 下的那几份，构建时复制进
 * assets），不是硬编码的界面。任何改动都必须生成新版本文件，不覆盖已收集数据所依据的题目定义。
 */
data class SurveyForm(
    val formKey: String,
    val formVersion: String,
    val translationVersion: String,
    val title: Map<String, String>,
    val intro: Map<String, String>?,
    val questions: List<Question>,
) {
    data class TextInput(val maxChars: Int, val hint: Map<String, String>?, val optional: Boolean?)

    data class Option(
        val code: String,
        val label: Map<String, String>,        // 语言码 → 显示文字
        /** 与其余选项互斥（如「没有困难」「不愿回答」） */
        val exclusive: Boolean,
        val textInput: TextInput?,
    )

    data class Question(
        val questionId: String,
        val type: String,                      // single | multi | text
        val question: Map<String, String>,
        val hint: Map<String, String>?,
        val options: List<Option>,
        val maxSelections: Int?,               // PRE06 为 2
        val textInput: TextInput?,
        /** B02 的国家列表来自平台本地化资源 */
        val optionSource: String?,
    ) {
        val exclusiveCodes: Set<String> get() = options.filter { it.exclusive }.map { it.code }.toSet()
    }

    companion object {
        val FORM_KEYS = listOf("background_v1", "tone_needs_v1", "usability_short_v1")

        private fun texts(v: Any?): Map<String, String>? =
            (v as? Map<*, *>)?.entries?.mapNotNull { (k, x) ->
                if (k is String && x is String) k to x else null
            }?.toMap()

        private fun textInput(v: Any?): TextInput? = (v as? Map<*, *>)?.let {
            val o = v.obj()
            TextInput(o["max_chars"]?.i() ?: 500, texts(o["hint"]), o["optional"].bool())
        }

        fun parse(json: String): SurveyForm {
            val o = Json.parse(json).obj()
            return SurveyForm(
                formKey = o["form_key"].str()!!,
                formVersion = o["form_version"].str()!!,
                translationVersion = o["translation_version"].str()!!,
                title = texts(o["title"]) ?: emptyMap(),
                intro = texts(o["intro"]),
                questions = (o["questions"] as List<*>).map { raw ->
                    val q = raw.obj()
                    Question(
                        questionId = q["question_id"].str()!!,
                        type = q["type"].str()!!,
                        question = texts(q["question"]) ?: emptyMap(),
                        hint = texts(q["hint"]),
                        options = (q["options"] as? List<*>).orEmpty().map { ro ->
                            val op = ro.obj()
                            Option(op["code"].str()!!, texts(op["label"]) ?: emptyMap(),
                                   op["exclusive"].bool() ?: false, textInput(op["text_input"]))
                        },
                        maxSelections = q["max_selections"]?.i(),
                        textInput = textInput(q["text_input"]),
                        optionSource = q["option_source"].str(),
                    )
                },
            )
        }

        /**
         * 由草稿生成逐题答案。三种状态分别保存，**不用空值推断「没有问题」**。
         * 对应 Swift `SurveyFormView.answers(for:draft:)`。
         */
        fun answers(form: SurveyForm, draft: SurveyDraft, now: Long): List<SurveyAnswer> = form.questions.map { q ->
            val stamp = draft.answeredAt[q.questionId] ?: now
            val codes = draft.selections[q.questionId]
            if (!codes.isNullOrEmpty()) {
                // 「其他」的补充文字只随被选中的那个选项提交
                val note = q.options.filter { it.textInput != null && it.code in codes }
                    .mapNotNull { draft.texts["${q.questionId}.${it.code}"]?.trim() }
                    .firstOrNull { it.isNotEmpty() }
                return@map SurveyAnswer(q.questionId, SurveyAnswer.State.ANSWERED, codes.sorted(), note, stamp)
            }
            val text = draft.texts[q.questionId]?.trim()
            if (q.type == "text" && !text.isNullOrEmpty()) {
                return@map SurveyAnswer(q.questionId, SurveyAnswer.State.ANSWERED, null, text, stamp)
            }
            if (q.questionId in draft.skipped) {
                return@map SurveyAnswer(q.questionId, SurveyAnswer.State.SKIPPED, null, null, stamp)
            }
            SurveyAnswer(q.questionId, SurveyAnswer.State.NOT_ANSWERED, null, null, null)
        }
    }
}

/**
 * 作答时对草稿的修改（选项互斥、多选上限、跳过即清空）。界面只管显示，规则都在这里，便于测试。
 * 对应 Swift `SurveyFormView` 里的 toggle / skipCurrent。
 */
object SurveyEditing {

    /** 点一个选项。返回 (新草稿, 是否因超出上限被拦下) */
    fun toggle(form: SurveyForm, draft: SurveyDraft, q: SurveyForm.Question, code: String,
               now: Long): Pair<SurveyDraft, Boolean> {
        var current = draft.selections[q.questionId].orEmpty().toSet()
        val exclusives = q.exclusiveCodes
        when {
            q.type == "single" -> current = setOf(code)
            code in current -> current = current - code
            code in exclusives -> current = setOf(code)        // 互斥选项：清掉其余全部
            else -> {
                current = current - exclusives                  // 选普通项时先清掉互斥项
                val max = q.maxSelections
                if (max != null && current.size >= max) return draft to true
                current = current + code
            }
        }
        return store(draft, q, current, now) to false
    }

    /** 国家列表里选 / 取消一个国籍（不受预置选项限制） */
    fun toggleCountry(draft: SurveyDraft, q: SurveyForm.Question, code: String, now: Long): SurveyDraft {
        var current = draft.selections[q.questionId].orEmpty().toSet()
        current = if (code in current) current - code else (current - q.exclusiveCodes) + code
        return store(draft, q, current, now)
    }

    private fun store(draft: SurveyDraft, q: SurveyForm.Question, selection: Set<String>, now: Long): SurveyDraft {
        val selections = if (selection.isEmpty()) draft.selections - q.questionId
                         else draft.selections + (q.questionId to selection.sorted())
        // 取消了带补充文字的选项：文字一并丢掉，不留在草稿里
        val dropped = q.options.filter { it.textInput != null && it.code !in selection }
            .map { "${q.questionId}.${it.code}" }.toSet()
        return draft.copy(
            selections = selections, skipped = draft.skipped - q.questionId,
            answeredAt = draft.answeredAt + (q.questionId to now), texts = draft.texts - dropped,
        )
    }

    /** 改文字（自由文本题或「其他」的补充）。按 Unicode 字符截断，不按字节 */
    fun setText(draft: SurveyDraft, q: SurveyForm.Question, key: String, value: String, limit: Int,
                now: Long): SurveyDraft {
        val clipped = clip(value, limit)
        val texts = if (clipped.isEmpty()) draft.texts - key else draft.texts + (key to clipped)
        return if (key == q.questionId) {
            // 自由文本题：写了字就不算跳过
            draft.copy(texts = texts, skipped = draft.skipped - key, answeredAt = draft.answeredAt + (key to now))
        } else draft.copy(texts = texts)
    }

    /** 跳过这一题：不留任何内容——选项、选项的补充文字、自由文本都清掉 */
    fun skip(draft: SurveyDraft, q: SurveyForm.Question, now: Long): SurveyDraft = draft.copy(
        skipped = if (q.questionId in draft.skipped) draft.skipped else draft.skipped + q.questionId,
        selections = draft.selections - q.questionId,
        answeredAt = draft.answeredAt + (q.questionId to now),
        texts = draft.texts.filterKeys { it != q.questionId && !it.startsWith("${q.questionId}.") },
    )

    /** 按码点截断（阿拉伯文、汉字按字节会被误判超长；代理对不能拦腰截断） */
    fun clip(value: String, limit: Int): String {
        if (value.codePointCount(0, value.length) <= limit) return value
        return value.substring(0, value.offsetByCodePoints(0, limit))
    }
}

/**
 * 问卷界面上的固定文案（上一题、跳过、稍后填写…），与题面同出一份稿（`survey_ui_v1.json`），
 * **跟着问卷的语言走**而不是跟着 App 当前语言走。
 */
class SurveyUIStrings(json: String) {
    private val strings: Map<String, Map<String, String>> = runCatching {
        Json.parse(json).obj()["strings"].obj().mapValues { (_, v) ->
            v.obj().mapNotNull { (k, x) -> (x as? String)?.let { k to it } }.toMap()
        }
    }.getOrDefault(emptyMap())

    fun text(key: String, language: String): String = strings[key]?.get(language) ?: strings[key]?.get("en") ?: key
}
