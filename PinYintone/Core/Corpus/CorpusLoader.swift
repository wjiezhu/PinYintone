import Foundation

/// 语料库加载器：从 Bundle 读取 Resources/Corpus/lexemes.json。
///
/// 2026-11-19 起练习的词**随机给出**（`nextLexeme`、`ToneSequencer.advance`）；
/// `toneOrder` 只决定选词列表里的排列。下面是当年固定词序的由来，留作历史说明。
///
/// 实验可比性（关卡 2）：
/// - 关卡 2 走 `toneOrder` 定义的**固定词序**，所有学习者完全一致，
///   避免"练了哪些词"成为混杂变量淹没反馈方式的效应。
/// - 受试内设计（升级需求 §3.2）后，关卡 2 语料再按 `wordSet` 切成
///   两个难度相当的训练词集 + 一个不重叠的固定测试词集；条件绑定词集，
///   排序仍沿用 `toneOrder`，保证同一词集内部对所有被试同序。
/// - 游标写入 UserDefaults（每台设备每次安装独立），冷启动续接不归零，
///   避免每个 session 都从第一个词重新开始导致首词被过度采样。
final class CorpusLoader {

    // 勿删：见 CLAUDE.md 禁令 18（隐式析构在 iOS 18.5 / 26.2 上实测崩溃）
    nonisolated deinit {}

    static let shared = CorpusLoader()

    private let lexemes: [Lexeme]
    private var cursors: [LexemeCategory: Int] = [:]

    /// 选词列表里的排列：按 16 种声调组合依次列出，最后是 1+轻声（lex-2026.12-draft）。
    /// 2026-11-19 起练习随机出词，这个顺序不再决定练习的先后。以下为旧注释，留作历史说明：
    /// 关卡 2 固定词序（由易到难）。两组学习者按同一顺序推进。
    /// 依据：1+1 平调基准 → 轻声 → 单向调 → 调域跨度大的 1+3 →
    /// 先降后升的 3+1 / 4+3 → 全去声 4+4（最难，放最后避免开局劝退）。
    /// 未列入的 tone 词条按 JSON 原序追加在后，便于后续扩充语料。
    private static let toneOrder: [String] = [
        "yisheng", "jintian", "feiji", "gongsi",  // 1+1 声调组合
        "zhongguo", "feichang", "jinnian", "jiaren",  // 1+2 声调组合
        "shenti", "zhongwu", "jichang", "shangchang",  // 1+3 声调组合
        "gaoxing", "gongzuo", "shangdian", "yiyuan",  // 1+4 声调组合
        "mingtian", "zuotian", "shijian", "fangjian",  // 2+1 声调组合
        "tongxue", "xuexi", "mingnian", "lanqiu",  // 2+2 声调组合
        "niunai", "pingguo", "youyong", "menkou",  // 2+3 声调组合
        "xuexiao", "yanse", "hongse", "menpiao",  // 2+4 声调组合
        "laoshi", "shouji", "huoche", "yijing",  // 3+1 声调组合
        "nver", "qichuang", "xiaoshi", "lvyou",  // 3+2 声调组合
        "shuiguo", "shoubiao", "keyi", "suoyi",  // 3+3 声调组合
        "mifan", "zaofan", "zhunbei", "jiudian",  // 3+4 声调组合
        "mianbao", "shangban", "xiaban", "dajia",  // 4+1 声调组合
        "wenti", "daxue", "shangxue", "waiguo",  // 4+2 声调组合
        "diannao", "dianying", "hanyu", "ziji",  // 4+3 声调组合
        "xianzai", "dianshi", "hanzi", "yundong",  // 4+4 声调组合
        "xiuxi",  // 1+轻声
    ]

    private init() {
        lexemes = Self.loadFromBundle()
        restoreCursors()
    }

    /// 全部词条
    func loadLexemes() -> [Lexeme] { lexemes }

    /// 指定类别的词条
    func lexemes(in category: LexemeCategory) -> [Lexeme] {
        lexemes.filter { $0.category == category }
    }

    /// 指定类别的**实际推进顺序**（关卡 2 为固定词序，其它类别为 JSON 原序）
    func orderedPool(category: LexemeCategory) -> [Lexeme] {
        let pool = lexemes.filter { $0.category == category }
        guard category == .tone else { return pool }
        var remaining = pool
        var ordered: [Lexeme] = []
        for id in Self.toneOrder {
            if let i = remaining.firstIndex(where: { $0.id == id }) {
                ordered.append(remaining.remove(at: i))
            }
        }
        return ordered + remaining   // 未列入固定序的新词追加在后
    }

    /// **随机**返回该类别的下一词（送气练习用）；该类别为空时返回占位词。
    /// 一轮之内每个词出现一次，一轮走完换一轮新的顺序（`ShuffledOrder`）。
    /// 游标是「已经给出过几个词」，持久化，冷启动接着同一轮往下走。
    func nextLexeme(category: LexemeCategory) -> Lexeme {
        let pool = orderedPool(category: category)
        guard !pool.isEmpty else { return Self.placeholder(category) }
        let step = max(cursors[category] ?? 0, 0)
        let base = shuffleSeed(for: category)
        let round = step / pool.count
        var order = ShuffledOrder.permutation(count: pool.count, seed: base &+ round)
        // 新一轮的头一个词不与上一轮的最后一个相同
        if round > 0, pool.count > 1,
           ShuffledOrder.permutation(count: pool.count, seed: base &+ round - 1).last == order[0] {
            order.swapAt(0, 1)
        }
        setCursor(step + 1, for: category)
        return pool[order[step % pool.count]]
    }

    private func shuffleSeed(for category: LexemeCategory) -> Int {
        let key = "pt_corpus_shuffle_seed_\(category.rawValue)"
        if let saved = UserDefaults.standard.object(forKey: key) as? Int { return saved }
        let seed = ShuffledOrder.newSeed()
        UserDefaults.standard.set(seed, forKey: key)
        return seed
    }

    /// 当前游标在词表中的位置（1-based）与词表总数，供进度显示。
    func progress(category: LexemeCategory) -> (index: Int, total: Int) {
        let total = orderedPool(category: category).count
        guard total > 0 else { return (0, 0) }
        return (((cursors[category] ?? 0) % total) + 1, total)
    }

    /// 指定词集的词条，沿用 `toneOrder` 固定序（升级需求 §3.2）。
    /// 词集内部对所有被试同序，跨被试差异只来自条件与呈现顺序的反平衡。
    func tonePool(wordSet: WordSet) -> [Lexeme] {
        orderedPool(category: .tone).filter { $0.wordSet == wordSet }
    }

    /// 前测 / 后测使用的固定测试词集
    func assessmentPool() -> [Lexeme] { tonePool(wordSet: .assessment) }

    /// 已退出练习的旧词（lex-2026.10 / lex-2026.11-draft 有、lex-2026.12-draft 没有）。
    /// 只用于学习记录页把旧记录的编号显示成汉字，**不参与出题**。
    static let retiredHanzi: [String: String] = [
        "bangzhu": "帮助", "tingdong": "听懂", "dengdai": "等待", "pijiu": "啤酒", "pixie": "皮鞋", "baozhi": "报纸",
        "bingxiang": "冰箱", "banfa": "办法", "bianhua": "变化", "taiyang": "太阳", "tigao": "提高", "tongyi": "同意",
        "tebie": "特别", "diyi": "第一", "dongwu": "动物", "dangran": "当然", "duanlian": "锻炼", "keneng": "可能",
        "kuaile": "快乐", "kanjian": "看见", "kongtiao": "空调", "ganjing": "干净", "gongjin": "公斤", "ganmao": "感冒",
        "guanxin": "关心", "cidian": "词典", "caidan": "菜单", "zuijin": "最近", "zuoye": "作业", "changge": "唱歌",
        "chengshi": "城市", "zhaogu": "照顾", "zhengzai": "正在", "qiguai": "奇怪", "qingjia": "请假", "jijie": "季节",
        "pashan": "爬山", "paidui": "排队", "guowai": "国外", "canguan": "参观", "congxiao": "从小", "cuowu": "错误",
        "caise": "彩色", "zengjia": "增加", "ziyou": "自由", "zoulu": "走路", "zidian": "字典", "chifan": "吃饭",
        "chenshan": "衬衫", "chidao": "迟到", "zhuyao": "主要", "zhoumo": "周末", "qifei": "起飞", "qishi": "其实",
        "qiche": "汽车", "qiutian": "秋天", "jihui": "机会", "jiehun": "结婚", "jiejue": "解决", "jianmian": "见面",
        "sushe": "宿舍", "heshui": "喝水", "jingli": "经理", "qingchu": "清楚", "canjia": "参加", "zaocan": "早餐",
        "xiangxin": "相信", "xiangjiao": "香蕉", "huanying": "欢迎", "gongyuan": "公园", "xinwen": "新闻",
        "turan": "突然", "qianbi": "铅笔", "heiban": "黑板", "shengri": "生日", "guojia": "国家", "nianqing": "年轻",
        "yinhang": "银行", "huida": "回答", "liuxue": "留学", "nianji": "年级", "meiyou": "没有", "ruguo": "如果",
        "erqie": "而且", "rongyi": "容易", "wenhua": "文化", "ranhou": "然后", "jiemu": "节目", "beijing": "北京",
        "haochi": "好吃", "yiqian": "以前", "youming": "有名", "xizao": "洗澡", "liaojie": "了解", "bisai": "比赛",
        "liwu": "礼物", "nuli": "努力", "manyi": "满意", "dangao": "蛋糕", "jiankang": "健康", "renzhen": "认真",
        "fangxin": "放心", "miantiao": "面条", "lianxi": "练习", "ditu": "地图", "fuxi": "复习", "xiawu": "下午",
        "zaijian": "再见",
    ]

    /// 按 id 查找
    func lexeme(id: String) -> Lexeme? {
        lexemes.first { $0.id == id }
    }

    /// 重置某类别游标（仅调试/重新开始实验用）
    func resetCursor(category: LexemeCategory) {
        setCursor(0, for: category)
    }

    // MARK: - 游标持久化

    /// UserDefaults 本身即"每设备每安装"独立，无需再拼 deviceID；
    /// 且 CorpusLoader 非 MainActor，避免触碰 UIDevice。
    private static func cursorKey(_ category: LexemeCategory) -> String {
        "pt_corpus_cursor_\(category.rawValue)"
    }

    private func restoreCursors() {
        for category in [LexemeCategory.tone, .aspiration] {
            let saved = UserDefaults.standard.integer(forKey: Self.cursorKey(category))
            if saved > 0 { cursors[category] = saved }
        }
    }

    private func setCursor(_ value: Int, for category: LexemeCategory) {
        cursors[category] = value
        UserDefaults.standard.set(value, forKey: Self.cursorKey(category))
    }

    // MARK: - 私有

    private static func loadFromBundle() -> [Lexeme] {
        guard let url = Bundle.main.url(forResource: "lexemes", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let decoded = try? JSONDecoder().decode([Lexeme].self, from: data)
        else { return [] }
        return decoded
    }

    private static func placeholder(_ category: LexemeCategory) -> Lexeme {
        Lexeme(
            id: "placeholder",
            hanzi: "你好",
            pinyin: "nǐ hǎo",
            tones: [3, 3],
            category: category,
            focus: "",
            french: "Bonjour",
            darija: "Salam (سلام)",
            audioFilename: nil,
            wordSet: category == .tone ? .set1 : nil
        )
    }
}
