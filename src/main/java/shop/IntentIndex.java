package shop;

import java.util.*;
import java.util.regex.Pattern;

/** Small, deterministic nearest-neighbour classifier for Chinese shopping requests. */
final class IntentIndex {
  enum Scene {
    STUDY("学习自习", "阅读灯 方格本 座钟 笔筒 夹板 翻页历 耳机", "备考自习室图书馆考研复习", "读书学习写作业看书阅读", "宿舍学习桌学生文具做笔记"),
    DESK("桌面办公", "键盘 鼠标 音箱 阅读灯 座钟 笔筒 翻页历 夹板 充电头", "桌搭办公电脑桌书桌布置", "办公室工位键鼠桌面", "居家办公码字程序员打字"),
    CAMP("露营出游", "提灯 帆布椅 收纳箱 观景镜 随行瓶 双肩包 便帽", "户外露营帐篷野餐", "徒步爬山郊游登山", "周末出游旅行野外过夜"),
    TRAVEL("日常通勤", "双肩包 帆布袋 长伞 随行瓶 充电头 耳机 零钱包 围巾", "上下班通勤地铁公交", "下雨出门日常出行", "上学背包随身携带出差"),
    SPORT("运动训练", "瑜伽垫 跳绳 哑铃 篮球 球拍 训练环 随行瓶", "运动锻炼健身训练", "居家塑形拉伸球类跳操", "打球力量训练跑步"),
    HOME("居家放松", "陶杯 茶壶 花器 靠枕 蘑菇灯 矮凳 音箱", "居家放松布置房间卧室", "客厅家居装饰喝茶", "床头睡前沙发休息"),
    MUSIC("音乐影音", "耳机 音箱 收音机", "听歌听音乐听播客", "放歌音响播放专辑", "安静降噪听英语"),
    GIFT("礼物灵感", "陶杯 围巾 花器 方格本 座钟 蘑菇灯 音箱 帆布袋", "送礼物生日礼物", "朋友同学纪念日小礼品", "送给家人节日礼物伴手礼");
    final String title;
    final List<String> items;
    final String[] examples;

    Scene(String title, String items, String... examples) {
      this.title = title;
      this.items = List.of(items.split(" "));
      this.examples = examples;
    }
  }

  private record Sample(Scene scene, Map<String, Double> vector) {}

  private static final List<Sample> corpus = new ArrayList<>();
  private static final Map<String, Double> idf = new HashMap<>();
  private static final Pattern NON_WORD = Pattern.compile("[^\\p{IsHan}a-z]+");

  static {
    var docs = new ArrayList<Sample>();
    for (var scene : Scene.values())
      for (var text : scene.examples) {
        var counts = features(text);
        docs.add(new Sample(scene, counts));
        counts.keySet().forEach(k -> idf.merge(k, 1d, Double::sum));
      }
    idf.replaceAll((k, v) -> Math.log((docs.size() + 1) / (v + 1)) + 1);
    for (var s : docs) corpus.add(new Sample(s.scene, normalize(s.vector)));
  }

  private static Map<String, Double> features(String text) {
    Map<String, Double> counts = new HashMap<>();
    for (String part : NON_WORD.split(text.toLowerCase(Locale.ROOT))) {
      for (int n = 1; n <= 3; n++)
        for (int i = 0; i + n <= part.length(); i++)
          counts.merge(part.substring(i, i + n), n == 1 ? 0.32 : 1.0, Double::sum);
    }
    return counts;
  }

  private static Map<String, Double> normalize(Map<String, Double> v) {
    v.replaceAll((k, n) -> n * idf.getOrDefault(k, 0d));
    double length = Math.sqrt(v.values().stream().mapToDouble(x -> x * x).sum());
    if (length > 0) v.replaceAll((k, n) -> n / length);
    return v;
  }

  static Scene infer(String text) {
    var query = normalize(features(text));
    Scene best = null;
    double max = .09;
    for (var s : corpus) {
      double score = 0;
      boolean phrase = false;
      for (var e : query.entrySet()) {
        double value = s.vector.getOrDefault(e.getKey(), 0d);
        score += value * e.getValue();
        if (value > 0 && e.getKey().length() > 1) phrase = true;
      }
      if (phrase && score > max) {
        max = score;
        best = s.scene;
      }
    }
    return best;
  }
}
