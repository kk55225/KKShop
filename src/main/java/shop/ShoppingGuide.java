package shop;

import static shop.IntentIndex.Scene;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

final class ShoppingGuide {
  static final List<String> TYPES =
      List.of(
          "耳机", "音箱", "键盘", "鼠标", "充电头", "收音机", "阅读灯", "方格本", "翻页历", "座钟", "笔筒", "夹板", "陶杯", "花器",
          "靠枕", "茶壶", "蘑菇灯", "矮凳", "双肩包", "随行瓶", "提灯", "帆布椅", "观景镜", "收纳箱", "瑜伽垫", "跳绳", "哑铃", "篮球",
          "球拍", "训练环", "帆布袋", "便帽", "长伞", "零钱包", "圆框镜", "围巾");
  private static final Map<String, String> ALIASES =
      Map.ofEntries(
          Map.entry("台灯", "阅读灯"),
          Map.entry("水杯", "随行瓶"),
          Map.entry("水壶", "随行瓶"),
          Map.entry("书包", "双肩包"),
          Map.entry("背包", "双肩包"),
          Map.entry("音响", "音箱"),
          Map.entry("日历", "翻页历"),
          Map.entry("台历", "翻页历"),
          Map.entry("闹钟", "座钟"),
          Map.entry("笔记本", "方格本"),
          Map.entry("帽子", "便帽"),
          Map.entry("雨伞", "长伞"),
          Map.entry("眼镜", "圆框镜"),
          Map.entry("充电器", "充电头"),
          Map.entry("望远镜", "观景镜"),
          Map.entry("露营灯", "提灯"));
  private static final String NUM = "([0-9]+(?:\\.[0-9]{1,2})?)";
  private static final Pattern RANGE = Pattern.compile(NUM + "(?:元|块)?(?:到|至|~|～|-|—)" + NUM);
  private static final Pattern PRICE =
      Pattern.compile(
          "(?:(?<prefix>不低于|不少于|至少|最低|下限|高于|大于|超过|不超过|不高于|预算|最多|最高|限价|低于|小于|¥|上限)(?:是|为|在|约|大概)?(?:¥)?)?"
              + NUM
              + "(?<unit>元|块钱|块)?(?<suffix>起步|起|以上|及以上|以内|以下|封顶|之内|左右)?");

  // Scope negation to a list, ending at punctuation or a new positive request.
  private static final Pattern NEGATIVE =
      Pattern.compile(
          "(?:不要|不想要|排除|不考虑|不需要|不买|别推荐|除了)(?:买|推荐)?(?:(?!想买|想要|只要|换成|改成|改要|但要|只推荐|推荐|之外|以外)[^,。!?;])+");

  record Goods(
      int id,
      int sid,
      String name,
      String spec,
      String detail,
      String category,
      int stock,
      int cents) {}

  record Pick(int sid, int cents, int stock, String reason) {}

  record Result(
      String mode,
      String topic,
      Integer minCents,
      Integer maxCents,
      boolean fallback,
      List<Pick> picks) {}

  record Budget(int min, Integer max) {}

  private record Match(Goods goods, int rank, String reason) {}

  private static int money(String n) {
    try {
      return new BigDecimal(n).movePointRight(2).intValueExact();
    } catch (ArithmeticException e) {
      throw new Problem(400, "金额超出范围");
    }
  }

  private static final Pattern CN_PRICE =
      Pattern.compile("[零〇一二两三四五六七八九十百千]{1,9}(?=元|块|以内|以下|以上|起|左右|封顶|至|到)");

  private static String normalizePrice(String query) {
    return CN_PRICE
        .matcher(query)
        .replaceAll(
            match -> {
              int value = 0, n = 0;
              for (char c : match.group().replace('两', '二').replace('〇', '零').toCharArray()) {
                int digit = "零一二三四五六七八九".indexOf(c);
                if (digit >= 0) n = n * 10 + digit;
                else {
                  int unit =
                      switch (c) {
                        case '十' -> 10;
                        case '百' -> 100;
                        default -> 1000;
                      };
                  value += Math.max(1, n) * unit;
                  n = 0;
                }
              }
              return String.valueOf(value + n);
            });
  }

  static Budget budget(String query, Integer hardLimit) {
    if (hardLimit != null && hardLimit < 0) throw new Problem(400, "预算不能为负");
    int min = 0;
    Integer max = hardLimit;
    var range = RANGE.matcher(query);
    while (range.find()) {
      min = Math.max(min, money(range.group(1)));
      int hi = money(range.group(2));
      max = max == null ? hi : Math.min(hi, max);
    }
    // Intersect all explicit bounds, including the UI's optional cap.
    var amount = PRICE.matcher(range.replaceAll(" "));
    while (amount.find()) {
      String prefix = Objects.toString(amount.group("prefix"), "");
      String suffix = Objects.toString(amount.group("suffix"), "");
      if (prefix.isEmpty() && suffix.isEmpty() && amount.group("unit") == null) continue;
      int value = money(amount.group(2));
      boolean strictLower = Set.of("高于", "大于", "超过").contains(prefix);
      if (strictLower
          || Set.of("不低于", "不少于", "至少", "最低", "下限").contains(prefix)
          || suffix.contains("以上")
          || suffix.startsWith("起")) {
        if (strictLower && value == Integer.MAX_VALUE) throw new Problem(400, "金额超出范围");
        min = Math.max(min, strictLower ? value + 1 : value);
      } else {
        if (prefix.equals("低于") || prefix.equals("小于")) {
          if (value == 0) throw new Problem(400, "请输入大于零的上限");
          value--;
        }
        max = max == null ? value : Math.min(value, max);
      }
    }
    if (max != null && min > max) throw new Problem(400, "请检查价格范围，上限低于最低预算");
    return new Budget(min, max);
  }

  static Result search(
      List<Goods> goods,
      String input,
      Integer limit,
      String mode,
      boolean fallback,
      GuideModel.Hint hint) {
    String query =
        Normalizer.normalize(input, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT)
            .replaceAll("\\s+", "");
    query = normalizePrice(query);
    query =
        query
            .replace("不要超过", "不超过")
            .replace("不能超过", "不超过")
            .replace("不要低于", "不低于")
            .replace("不能低于", "不低于");
    var budget = budget(query, limit);
    if (!query.contains("笔记本电脑"))
      for (var a : ALIASES.entrySet()) query = query.replace(a.getKey(), a.getValue());
    List<String> negatives = NEGATIVE.matcher(query).results().map(MatchResult::group).toList();
    Set<String> include = new HashSet<>(), exclude = new HashSet<>(), colors = new HashSet<>();
    for (String type : TYPES)
      if (query.contains(type)) {
        if (negatives.stream().anyMatch(n -> n.contains(type))) exclude.add(type);
        else include.add(type);
      }
    for (var g : goods)
      if (g.spec.length() >= 2 && query.contains(g.spec.toLowerCase(Locale.ROOT))) {
        if (negatives.stream().anyMatch(n -> n.contains(g.spec.toLowerCase(Locale.ROOT))))
          exclude.add(g.spec);
        else colors.add(g.spec);
      }
    // A concrete product request takes priority over a nearby activity (e.g. 电脑 vs 电脑桌).
    if (include.isEmpty()) {
      for (String literal :
          List.of(
              "笔记本电脑", "台式电脑", "平板电脑", "电冰箱", "电视机", "空气炸锅", "洗衣机", "投影仪", "打印机", "显示器", "咖啡机",
              "智能手机", "自行车", "跑步机")) {
        if (query.contains(literal) && negatives.stream().noneMatch(n -> n.contains(literal)))
          include.add(literal);
      }
    }
    if (include.isEmpty()
        && hint != null
        && !hint.item().isBlank()
        && !exclude.contains(hint.item())) include.add(hint.item());
    Scene scene = hint != null && hint.scene() != null ? hint.scene() : IntentIndex.infer(query);
    var candidates = new ArrayList<Match>();
    final String text = query;
    String tokens =
        text.replaceAll(
            "[0-9.]+(?:块钱|元|块)?|以内|以下|及以上|以上|起步|起|左右|不超过|不低于|不少于|至少|最低|下限|高于|大于|超过|低于|小于|上限|最多|预算|推荐|我想买|帮我|适合|有货|便宜|商品|看看|买个|一款|的|[，。？！,!?]",
            "");
    for (var g : goods) {
      if (g.stock <= 0 || g.cents < budget.min || budget.max != null && g.cents > budget.max)
        continue;
      if (!colors.isEmpty() && !colors.contains(g.spec)) continue;
      if (exclude.stream().anyMatch(w -> g.name.contains(w) || g.spec.equals(w))) continue;
      if (!include.isEmpty() && include.stream().noneMatch(g.name::contains)) continue;
      int rank = 0;
      String reason = "";
      if (!include.isEmpty()) {
        rank = 100;
        reason = "符合指定品类";
      }
      if (colors.contains(g.spec)) {
        rank += 80;
        reason = "匹配规格 · " + g.spec;
      }
      if (text.contains(g.name.toLowerCase(Locale.ROOT))) {
        rank += 200;
        reason = "商品名匹配";
      }
      if (text.contains(g.category)) {
        rank += 60;
        reason = "分类 · " + g.category;
      }
      if (tokens.length() >= 2
          && (g.name + g.spec + g.category).toLowerCase(Locale.ROOT).contains(tokens)) {
        rank += 50;
        reason = "关键词匹配";
      }
      if (scene != null) {
        for (int i = 0; i < scene.items.size(); i++)
          if (g.name.contains(scene.items.get(i))) {
            rank += 30 - i;
            if (reason.isEmpty()) reason = scene.title + " · " + scene.items.get(i);
            break;
          }
      }
      if (rank == 0 && tokens.matches("[到至~—-]*") && (budget.max != null || budget.min > 0)) {
        rank = 1;
        reason = "在预算内";
      }
      if (rank > 0) candidates.add(new Match(g, rank, reason));
    }
    candidates.sort(
        Comparator.comparingInt(Match::rank)
            .reversed()
            .thenComparingInt(m -> m.goods.cents)
            .thenComparingInt(m -> m.goods.sid));
    Set<Integer> seen = new HashSet<>();
    var picks =
        candidates.stream()
            .filter(m -> seen.add(m.goods.id))
            .limit(4)
            .map(m -> new Pick(m.goods.sid, m.goods.cents, m.goods.stock, m.reason))
            .toList();
    String topic =
        scene != null
            ? scene.title
            : !include.isEmpty() ? "指定品类" : !colors.isEmpty() ? "指定规格" : "商品匹配";
    return new Result(
        mode, topic, budget.min == 0 ? null : budget.min, budget.max, fallback, picks);
  }
}
