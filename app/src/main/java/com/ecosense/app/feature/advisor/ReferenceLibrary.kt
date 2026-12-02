package com.ecosense.app.feature.advisor

import android.content.Context
import com.ecosense.app.core.data.seed.InitialSeedData
import com.ecosense.app.core.model.KnowledgeEntry
import com.ecosense.app.core.model.PollutionType
import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
internal data class ReferenceArticle(
    val id: String,
    val factor: PollutionType,
    val code: String,
    val title: String,
    val publisher: String,
    val url: String,
    val summary: String,
    val keywords: List<String>
)

internal class ReferenceLibrary(
    val articles: List<ReferenceArticle> = emptyList(),
    private val governanceEntries: List<KnowledgeEntry> = emptyList()
) {
    private val articlesById = articles.associateBy { it.id }
    private val terms = articles.associate { article -> article.id to article.keywords.map(::searchKey) }

    operator fun get(id: String): ReferenceArticle? = articlesById[id] ?: governanceEntries.firstOrNull { it.id == id }?.asArticle()

    fun governance(factor: PollutionType, query: String = ""): List<KnowledgeEntry> {
        val terms = query.split(Regex("[\\s,，、/]+")).map(::searchKey).filter(String::isNotEmpty)
        if (query.isNotBlank() && terms.isEmpty()) return emptyList()
        return governanceEntries.filter { entry ->
            if (entry.pollutionType != factor) return@filter false
            val searchable = searchKey("${entry.scenarioTag} ${entry.keywords} ${entry.title}")
            terms.all(searchable::contains)
        }
    }

    fun governanceForQuestion(question: String): ReferenceArticle? {
        val id = Regex("《(kb_[a-z0-9_]+)》").find(question)?.groupValues?.get(1) ?: return null
        return governanceEntries.firstOrNull { it.id == id }?.asArticle()
    }

    fun match(question: String, factor: PollutionType? = null): List<ReferenceArticle> {
        val query = searchKey(question)
        val matches = articles.mapNotNull { article ->
            val byCode = searchKey(article.code).let { it.isNotEmpty() && it in query }
            val termScore = terms.getValue(article.id).filter { it.length >= 2 && it in query }
                .sumOf { it.length.coerceAtMost(8) }
            val score = termScore + if (byCode) 20 else 0
            if (score == 0) null else article to (score + if (factor == article.factor) 2 else 0)
        }.sortedByDescending { it.second }.map { it.first }
        return matches.ifEmpty { factor?.let { articles.filter { article -> article.factor == it } }.orEmpty() }
            .take(2)
    }

    fun noiseLimitAnswer(question: String): Pair<ReferenceArticle, String>? {
        val source = articlesById["noise-quality"] ?: return null
        if ("gb3096" !in searchKey(question) || "限值" !in question || "比较" in question || "区别" in question) return null
        val zone = zonePattern.findAll(question).map { match ->
            val token = match.groupValues[1].lowercase(Locale.ROOT)
            chineseZones[token] ?: token
        }.distinct().singleOrNull() ?: return null
        val (day, night) = noiseLimits[zone] ?: return null
        return source to "按 GB 3096-2008 表 1，$zone 类声环境功能区的昼间限值是 $day dB(A)，夜间限值是 $night dB(A)。" +
            "应用时请核对测点的正式功能区和昼夜时段。"
    }

    fun experimentProtocolAnswer(question: String): Pair<ReferenceArticle, String>? {
        val query = searchKey(question)
        val protocols = articles.filter { it.id.startsWith("lab-") }
        val article = protocols.singleOrNull { searchKey(it.code) in query } ?: run {
            if (listOf("实验方案", "实验步骤", "对照实验", "实验流程").none(query::contains)) return null
            protocols.singleOrNull { protocol ->
                searchKey(protocol.factor.labelZh) in query ||
                    terms.getValue(protocol.id).any { it.length >= 2 && it in query }
            }
        } ?: return null
        return article to "${article.title}\n\n${article.summary}"
    }

    companion object {
        fun fromAssets(context: Context): ReferenceLibrary {
            fun read(file: String): List<ReferenceArticle> = context.assets.open(file)
                .bufferedReader(Charsets.UTF_8).use { aiJson.decodeFromString(it.readText()) }
            return ReferenceLibrary(read("advisor_references.json") + read("advisor_calculations.json") +
                read("advisor_experiments.json"), InitialSeedData.loadKnowledgeFromAssets(context).map { it.toDomain() })
        }
    }
}

internal fun KnowledgeEntry.governanceSections(): List<Pair<String, String>> = listOf(
    "污染源控制" to sourceControl,
    "传播途径控制" to pathControl,
    "接收端防护" to receiverProtection,
    "适用条件" to applicableConditions,
    "效果评价方法" to evaluationMethod
).map { (heading, body) -> heading to body.replaceFirst(Regex("^\\s*[1-5]\\.\\s*[^：:]+[：:]\\s*"), "") }

internal fun governanceQuestion(id: String, title: String): String =
    "请依据本地治理资料《$id》里的《$title》，说明可以先做哪项措施、为何适用，以及如何安排治理前后复测。"

private fun KnowledgeEntry.asArticle() = ReferenceArticle(
    id, pollutionType, "治理资料", title, "EcoSense 本地知识库", "",
    governanceSections().joinToString("\n\n") { (heading, body) -> "$heading　$body" } + "\n\n参考资料　$standardRefs",
    keywords.split(',')
)

private val zonePattern = Regex("""(?<!\d)([0-3]|4[abAB]|[零一二三])\s*类""")
private val chineseZones = mapOf("零" to "0", "一" to "1", "二" to "2", "三" to "3")
private val noiseLimits = mapOf(
    "0" to (50 to 40), "1" to (55 to 45), "2" to (60 to 50),
    "3" to (65 to 55), "4a" to (70 to 55), "4b" to (70 to 60)
)

private fun searchKey(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
