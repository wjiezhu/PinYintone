package joy.pinyintone.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/** 生成任务：读 iOS Localizations 目录与键名单，写出各语言 res 目录下的 strings_ios.xml */
abstract class GenerateIosStringsTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val localizationsDir: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val keysFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val root = localizationsDir.get().asFile
        val sources = IosStrings.LANGUAGES.keys.associateWith {
            File(root, "$it.lproj/Localizable.strings").readText()
        }
        val keys = IosStrings.parseKeys(keysFile.get().asFile.readText())
        val out = outputDir.get().asFile
        out.deleteRecursively()
        for ((dir, xml) in IosStrings.generate(sources, keys)) {
            File(out, dir).apply { mkdirs() }.resolve("strings_ios.xml").writeText(xml)
        }
    }
}

/**
 * 把两端共用的只读材料复制进 App 的 assets：语料（`Corpus/lexemes.json`）、研究词表
 * （`Corpus/research_lexicon.json`）、问卷定义与问卷界面文案（`Surveys/` 下的 JSON）。
 * 构建时复制，仓库里不另存一份——改材料只改 iOS 那一份，两端同时生效；
 * 研究配置绑定的词表与问卷版本因此两端天然一致。
 */
abstract class CopySharedCorpusTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val lexemesFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val researchLexiconFile: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val surveysDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        lexemesFile.get().asFile.copyTo(File(out, "lexemes.json"))
        researchLexiconFile.get().asFile.copyTo(File(out, "research_lexicon.json"))
        val surveys = File(out, "surveys").apply { mkdirs() }
        surveysDir.get().asFile.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }
            .forEach { it.copyTo(File(surveys, it.name)) }
    }
}

/**
 * App 图标：用 iOS 那张（`Assets.xcassets/AppIcon.appiconset/icon-1024.png`），构建时复制进生成的资源目录，
 * 作为自适应图标的背景层。两端同一个图标，仓库里不另存一份。
 */
abstract class CopyAppIconTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val iconFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val dir = File(out, "drawable-nodpi").apply { mkdirs() }
        iconFile.get().asFile.copyTo(File(dir, "ic_launcher_art.png"))
    }
}

class IosStringsPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.tasks.register("generateIosStrings", GenerateIosStringsTask::class.java) {
            it.group = "pinyintone"
            it.description = "从 iOS 的 Localizable.strings 生成 Android 字符串资源"
            it.localizationsDir.set(project.rootProject.layout.projectDirectory.dir("../PinYintone/Resources/Localizations"))
            it.keysFile.set(project.layout.projectDirectory.file("ios-strings.keys"))
            it.outputDir.set(project.layout.buildDirectory.dir("generated/iosStrings/res"))
        }
        project.tasks.register("copyAppIcon", CopyAppIconTask::class.java) {
            it.group = "pinyintone"
            it.description = "把 iOS 的 App 图标复制进生成的资源目录"
            it.iconFile.set(project.rootProject.layout.projectDirectory
                .file("../PinYintone/Assets.xcassets/AppIcon.appiconset/icon-1024.png"))
            it.outputDir.set(project.layout.buildDirectory.dir("generated/appIcon/res"))
        }
        project.tasks.register("copySharedCorpus", CopySharedCorpusTask::class.java) {
            it.group = "pinyintone"
            it.description = "把两端共用的语料、研究词表与问卷定义复制进 assets"
            val resources = project.rootProject.layout.projectDirectory.dir("../PinYintone/Resources")
            it.lexemesFile.set(resources.file("Corpus/lexemes.json"))
            it.researchLexiconFile.set(resources.file("Corpus/research_lexicon.json"))
            it.surveysDir.set(resources.dir("Surveys"))
            it.outputDir.set(project.layout.buildDirectory.dir("generated/sharedCorpus/assets"))
        }
    }
}
