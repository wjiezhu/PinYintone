package joy.pinyintone.core.research

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str

/**
 * 研究词表：`lexeme_id`（稳定）→ `lexeme_version_id`（版本级）的映射。对应 Swift `ResearchLexicon.swift`。
 *
 * 与 iOS、后端种子脚本读**同一份** `research_lexicon.json`。上报研究数据时一律经本类型转换——
 * 把稳定编号当版本级编号发出去，词条外键会全部悬空。
 */
class ResearchLexicon(json: String) {

    val lexiconVersion: String?
    private val versionIDs: Map<String, String>

    init {
        val o = runCatching { Json.parse(json).obj() }.getOrNull()
        lexiconVersion = o?.get("lexiconVersion").str()
        versionIDs = (o?.get("entries") as? List<*>).orEmpty().mapNotNull { raw ->
            val e = raw.obj()
            val id = e["lexemeID"].str() ?: return@mapNotNull null
            val version = e["lexemeVersionID"].str() ?: return@mapNotNull null
            id to version
        }.toMap()
    }

    /** 取版本级编号。词表里没有该词时返回 null——**不回退成稳定编号** */
    fun versionID(lexemeID: String?): String? = lexemeID?.let { versionIDs[it] }
}
