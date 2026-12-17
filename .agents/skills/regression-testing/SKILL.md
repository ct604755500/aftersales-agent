---
name: regression-testing
description: 对照原始用例验证升级、权限、浏览器操作和服务异常恢复。
---
# 回归测试

在独立 H2 和回环服务执行 tools/verify.ps1 -Offline；页面变更再运行 tools/verify-browser.ps1。检查 docs/plan-replay.tsv 对应测试及跨企业、在途和否定语句。对比旧库迁移、空库初始化以及打包排除。外部实测必须独立记录。
