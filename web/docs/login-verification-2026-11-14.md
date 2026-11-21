# 登录页布局修正

2026-11-14，针对用户反馈的桌面留白失衡和锁图标过大。

- 登录页由单张窄卡片改为最大920px的左右布局：品牌及功能介绍／登录表单。
- 手机≤640px为单列，隐藏介绍正文，保留品牌和表单。
- 图标使用el-icon容器，锁固定14×14px，SVG显式限定1em。
- 表单标签顶部对齐，输入框和提交按钮最小44px；认证逻辑未修改。

实际验证：

1. web目录`npm run build`通过。
2. server目录使用缓存Maven3.9.9、JDK25，执行`mvn.cmd -o -s E:\ClassAegis\.tools\maven-proxy-settings.xml -DskipTests package`，BUILD SUCCESS。此轮样式改动未重跑后端测试。
3. 更新任务自己的18086预览JAR，浏览器刷新后观察到新桌面布局。
4. 390×844视口实际检查：document clientWidth=390、scrollWidth=390，无横向溢出；锁SVG实测14×14px。
5. 截图后调用viewport.reset恢复默认视口，保留预览标签。未输入凭据或执行登录。

[桌面截图](screenshots/login-desktop-v2.jpg) · [手机截图](screenshots/login-mobile-v2.jpg)

现有主包大于500kB构建警告仍存在，非本次布局修改范围。
