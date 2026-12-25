import XCTest
@testable import PinYintone

final class CorpusLoaderTests: XCTestCase {

    func testCorpusLoadsAllWords() {
        // 验证 lexemes.json 解码成功（捕获 JSON schema 错误）。
        // 2026-12-02 起（lex-2026.12-draft）全部取自《HSK考试大纲》（2025）一、二级：声调 65 词、送气 40 词
        XCTAssertEqual(CorpusLoader.shared.loadLexemes().count, 105)
    }

    func testCategorySplit() {
        XCTAssertEqual(CorpusLoader.shared.lexemes(in: .aspiration).count, 40, "送气关卡 40 词")
        XCTAssertEqual(CorpusLoader.shared.lexemes(in: .tone).count, 65, "声调关卡 65 词")
    }

    func testIDsAndHanziAreUnique() {
        let words = CorpusLoader.shared.loadLexemes()
        XCTAssertEqual(Set(words.map(\.id)).count, words.count)
        XCTAssertEqual(Set(words.map(\.hanzi)).count, words.count)
    }

    /// 16 种非轻声组合**各 4 个词**（研究者 2026-12-02 决定只用一、二级词，1+3、2+3 等组合在一、二级里可用的词只有 5–6 个）
    func testAllSixteenToneCombinationsAreCovered() {
        var counts: [String: Int] = [:]
        for word in CorpusLoader.shared.lexemes(in: .tone) where !word.tones.contains(5) {
            counts["\(word.tones[0])+\(word.tones[1])", default: 0] += 1
        }
        for first in 1...4 {
            for second in 1...4 {
                XCTAssertEqual(counts["\(first)+\(second)"] ?? 0, 4, "\(first)+\(second) 不是 4 个")
            }
        }
    }

    /// 声调词只有「休息」一个含轻声（研究者 2026-11-18 决定不再收轻声候选词，休息是原有词）
    func testOnlyXiuxiCarriesNeutralToneAmongToneWords() {
        let neutral = CorpusLoader.shared.lexemes(in: .tone).filter { $0.tones.contains(5) }.map(\.id)
        XCTAssertEqual(neutral, ["xiuxi"])
    }

    /// 全部是双音节词，各语言释义齐全
    func testWordsAreDisyllabicWithGlosses() {
        for word in CorpusLoader.shared.loadLexemes() {
            XCTAssertEqual(word.tones.count, 2, word.id)
            XCTAssertEqual(word.hanzi.count, 2, word.id)
            XCTAssertEqual(word.pinyin.split(separator: " ").count, 2, word.id)
            XCTAssertTrue(word.tones.allSatisfy { (1...5).contains($0) }, word.id)
            for gloss in [word.french, word.darija, word.spanish ?? "", word.italian ?? "", word.english ?? ""] {
                XCTAssertFalse(gloss.isEmpty, "\(word.id) 缺释义")
            }
        }
    }

    /// 送气词都写明考察的声母与方向，声母就是拼音的开头；10 个声母**各 4 个词**。
    /// c / z 一对暂不设：一、二级里以 c 开头的双音节词只有「从小」一个
    func testEveryAspirationWordDeclaresItsTarget() {
        let aspirated: Set<String> = ["p", "t", "k", "ch", "q"]
        let unaspirated: Set<String> = ["b", "d", "g", "zh", "j"]
        var perInitial: [String: Int] = [:]
        for word in CorpusLoader.shared.lexemes(in: .aspiration) {
            guard let target = word.aspirationTarget else {
                XCTFail("\(word.id) 缺 aspirationTarget"); continue
            }
            XCTAssertTrue(word.id.hasPrefix(target.initial), word.id)
            if target.initial.count == 1 {
                XCTAssertFalse(word.id.hasPrefix(target.initial + "h"), "\(word.id) 的声母写错了")
            }
            XCTAssertEqual(target.aspirated, aspirated.contains(target.initial), word.id)
            XCTAssertTrue(aspirated.union(unaspirated).contains(target.initial), word.id)
            perInitial[target.initial, default: 0] += 1
        }
        for initial in aspirated.union(unaspirated) {
            XCTAssertEqual(perInitial[initial] ?? 0, 4, "\(initial) 不是 4 个")
        }
    }

    /// 自测词集 assess-v2（2026-12-02 随新词表更换）
    func testAssessmentSet() {
        XCTAssertEqual(AssessmentSet.version, "assess-v2")
        XCTAssertEqual(Set(CorpusLoader.shared.assessmentPool().map(\.id)),
                       ["hanzi", "nver", "xuexi", "zhongwu"])
    }

    /// 旧词退出练习后，学习记录页仍能把旧记录显示成汉字
    func testRetiredWordsStillHaveHanziForHistory() {
        XCTAssertEqual(CorpusLoader.retiredHanzi["canjia"], "参加")
        XCTAssertNil(CorpusLoader.shared.lexeme(id: "canjia"), "旧词不得再出题")
        for (id, _) in CorpusLoader.retiredHanzi {
            XCTAssertNil(CorpusLoader.shared.lexeme(id: id), "\(id) 既在旧词表又在现行词表")
        }
    }

    func testAspirationFirstWord() {
        let first = CorpusLoader.shared.lexemes(in: .aspiration).first
        XCTAssertEqual(first?.hanzi, "跑步")
        XCTAssertEqual(first?.tones, [3, 4])
        XCTAssertFalse(first?.french.isEmpty ?? true, "应含法语释义")
        XCTAssertFalse(first?.darija.isEmpty ?? true, "应含 Darija 对译")
    }

    // MARK: - 词集划分（升级需求 §3.2）

    func testEveryToneLexemeHasWordSet() {
        for lex in CorpusLoader.shared.lexemes(in: .tone) {
            XCTAssertNotNil(lex.wordSet, "\(lex.id) 缺 wordSet，会落到无条件分支")
        }
    }

    func testAssessmentSetDisjointFromTrainingSets() {
        // 前后测词集与训练词集不重叠——增益比较的前提
        let assessment = Set(CorpusLoader.shared.assessmentPool().map(\.id))
        let training = Set(WordSet.trainingSets
            .flatMap { CorpusLoader.shared.tonePool(wordSet: $0) }.map(\.id))
        XCTAssertFalse(assessment.isEmpty)
        XCTAssertFalse(training.isEmpty)
        XCTAssertTrue(assessment.isDisjoint(with: training), "测试词集不得与训练词集重叠")
    }

    func testTrainingSetsAreDifficultyMatched() {
        // 两个训练词集的"声调组合"必须逐一配对
        func combos(_ set: WordSet) -> [[Int]] {
            CorpusLoader.shared.tonePool(wordSet: set).map(\.tones).sorted { "\($0)" < "\($1)" }
        }
        XCTAssertEqual(CorpusLoader.shared.tonePool(wordSet: .set1).count,
                       CorpusLoader.shared.tonePool(wordSet: .set2).count,
                       "两训练词集词数应相同")
        XCTAssertEqual(combos(.set1), combos(.set2), "两训练词集的声调组合应逐一配对")
    }

    func testNextLexemeCyclesWithinCategory() {
        // 连续取送气词应只返回送气类别，且循环不越界
        for _ in 0..<10 {
            XCTAssertEqual(CorpusLoader.shared.nextLexeme(category: .aspiration).category, .aspiration)
        }
    }
}
