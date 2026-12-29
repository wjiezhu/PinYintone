import XCTest
@testable import PinYintone

/// 研究词表映射。历史缺陷：曾把稳定编号当版本编号上报，外键全部悬空。
final class ResearchLexiconTests: XCTestCase {

    /// 研究词表必须真的随包发布（走 Bundle.main，与 App 实际加载路径一致）
    func testLexiconShipsInAppBundle() {
        XCTAssertNotNil(ResearchLexicon.lexiconVersion, "research_lexicon.json 未随包发布")
    }

    /// 语料里每个词都必须有版本编号，否则它的练习记录会带 nil 词条外键
    func testEveryCorpusLexemeHasVersionID() {
        let lexemes = CorpusLoader.shared.loadLexemes()
        XCTAssertFalse(lexemes.isEmpty)
        for lex in lexemes {
            XCTAssertNotNil(ResearchLexicon.versionID(for: lex.id),
                            "\(lex.hanzi)(\(lex.id)) 在研究词表中没有版本编号")
        }
    }

    /// 核心回归：版本编号**不是**稳定编号
    func testVersionIDIsNotTheStableID() {
        for lex in CorpusLoader.shared.loadLexemes() {
            XCTAssertNotEqual(ResearchLexicon.versionID(for: lex.id), lex.id,
                              "把稳定编号当版本编号上报会让外键全部悬空")
        }
    }

    /// 未知词条返回 nil，**不回退成稳定编号**
    func testUnknownLexemeReturnsNilNotFallback() {
        XCTAssertNil(ResearchLexicon.versionID(for: "no_such_word"))
        XCTAssertNil(ResearchLexicon.versionID(for: nil))
    }

    /// 版本编号全局唯一
    func testVersionIDsAreUnique() {
        let ids = CorpusLoader.shared.loadLexemes()
            .compactMap { ResearchLexicon.versionID(for: $0.id) }
        XCTAssertEqual(ids.count, Set(ids).count)
    }

    /// lex-2026.12-draft（2026-12-02）：只用《HSK考试大纲》（2025）一、二级词。
    /// 旧词表里仍在新范围、内容没变的词沿用原版本编号与核对状态；其中研究者 2026-10-14 核对过的 10 个保持已核对，
    /// 其余词还没有逐词核对：词表版本带 draft（服务端因此不会冻结成正式配置），新词不得标成已核对——**核对只能由研究者本人做**。
    func testOnlyResearcherReviewedWordsAreApproved() {
        XCTAssertEqual(ResearchLexicon.lexiconVersion, "lex-2026.12-draft")
        let reviewed: Set<String> = ["dianshi", "gaosu", "hanzi", "kaoshi", "paobu", "shenti", "xianzai", "xiuxi", "yisheng", "ziji"]
        for lex in CorpusLoader.shared.loadLexemes() {
            XCTAssertEqual(ResearchLexicon.isApproved(lex.id), reviewed.contains(lex.id),
                           "\(lex.hanzi)(\(lex.id)) 的核对状态不对")
        }
        XCTAssertEqual(ResearchLexicon.versionID(for: "paobu"), "c5184b45-4e86-4d92-9aae-d4dc67f2dfb1",
                       "已冻结词条的版本编号不得变")
        XCTAssertEqual(ResearchLexicon.versionID(for: "yisheng"), "bb25b3d5-6be2-4ddb-b6e7-868f6c01d1ce")
    }
}
