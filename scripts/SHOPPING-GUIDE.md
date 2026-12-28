# KKShop · 本机导购

双击 `KKShop-start.cmd`，打开 [智能导购](http://127.0.0.1:4198/?view=guide)。默认离线运行，无需账号或模型密钥。选择「300 元以内的自习好物」，把阅读灯和方格本加入对比。切换阅读灯为深绿，检查 4 元超预算提示。

试试「去自习，不要阅读灯和方格本」和「至少 100 元的自习用品」，分别核对排除项和单价下限。预算按单件普通标价筛选。运费、优惠券和活动价在相应结算页确认。登录后保留规格与购买数量，加入购物袋和提交订单均需你自己确认。演示资料为虚构信息，关闭服务即清空内存数据。

展开「帮我配一套」可以试算两至三件推荐商品的总价。用自习示例输入整套预算 96 元，检查方格本、笔筒和 8 元运费。到 [卖家概览](http://127.0.0.1:4198/seller) 查看待发货、退款申请和在售库存预警。

## 可选大模型

无需模型也可以使用场景分类、按预算筛选与商品对比。要在模型辅助模式下测试，请先停止正在运行的本版本，在体验包目录打开 PowerShell，设置本次进程的环境变量，再启动服务。

已在这台电脑安装 Ollama 和对应模型时，可以运行以下命令。将模型名改为本机已经安装、支持 JSON 输出的模型。

```powershell
$env:KKSHOP_AI_PROVIDER="ollama"
$env:KKSHOP_AI_MODEL="qwen3:4b"
./KKShop-start.cmd
```

使用阿里云百炼时，准备北京地域可用的服务凭据。建议通过私有的进程环境提供 `KKSHOP_AI_KEY`，不要把密钥写进启动脚本、代码、聊天或截图。下面的交互输入仅用于本机受控的 PowerShell 窗口。

```powershell
$env:KKSHOP_AI_PROVIDER="qwen"
$env:KKSHOP_AI_MODEL="qwen-plus"
$env:KKSHOP_AI_DAILY="10"
$secret = Read-Host "KKShop AI key" -AsSecureString
try {
  $env:KKSHOP_AI_KEY = [System.Net.NetworkCredential]::new("", $secret).Password
  ./KKShop-start.cmd
} finally {
  Remove-Item Env:KKSHOP_AI_KEY -ErrorAction SilentlyContinue
  $secret.Dispose()
}
```

模型只做分类，商品价格和库存由本机数据库提供。以买家身份登录后，在导购页勾选辅助选项，再提交需求。云端会收到本次文本和固定分类指令，可能产生费用，请勿输入个人信息。非预期响应或模型不可用时自动回退本地检索。密钥缺失时千问选项不显示。

配额为进程内共享计数，每个自然分钟最多 6 次，默认每天 30 次，UTC 零点重置，重启会重新计数。请在云服务侧另设额度。演示账号共享，禁止向公网开放。恢复本地模式时请在新的终端中将 `KKSHOP_AI_PROVIDER` 设为 `offline` 并重启。

[百炼兼容接口说明](https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope/) · [Ollama 接口说明](https://docs.ollama.com/api/openai-chat-completions)
