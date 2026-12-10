# 景德镇学院校园地图

校址：江西省景德镇市浮梁县浮梁大道 3 号，[学校官网](https://www.jdzu.edu.cn/)。

## 底图与数据许可

离线矢量底图为 WGS84，由两个独立数据层组成。它不是学校官方测绘或导航图，楼栋与道路可能有缺漏、时效和位置误差。未引用高德、百度底图或瓦片，也未嵌入校方导览原图。

- [OpenStreetMap 景德镇学院](https://www.openstreetmap.org/way/771255439)：校园边界、部分道路、原有建筑、运动场和水体；© OpenStreetMap contributors，[ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/)。[本地数据](../app/src/main/assets/maps/jdzu-osm.json)保留 OSM way ID；源范围为 `https://api.openstreetmap.org/api/0.6/map?bbox=117.230,29.379,117.246,29.388`。
- Qian Shi 等（2023），[A First High-quality Vector Data of Buildings in East Asian Countries Based on a Comprehensive Large-scale Mapping Framework](https://doi.org/10.5281/zenodo.8174931)，[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。从景德镇分区筛选校区内几何，重投影到 WGS84、修复几何并去除与已有建筑重叠的要素，新增 64 个建筑轮廓。[本地数据](../app/src/main/assets/maps/jdzu-building-footprints.json)保留原始要素编号。该数据是建筑轮廓，不提供楼名或实地校验。
- 景德镇市融媒体中心发布的[校园游览导览](https://www.thepaper.cn/newsDetail_forward_27483255)可另作地标名称与相对位置参考；已按校园布局和独立几何要素核对图书馆、学生活动中心、田径场等地标；建筑坐标和形状仍使用上述开放数据，未复制导览图形。

各地图数据层按各自许可分发，不适用项目代码的 MIT 许可；应用内地图下方保留出处。

## 用户流程

- 打开侧栏「地点」旁的地图按钮。点击已有标点预览，可选择该地点或打开 LAeq 原始记录。
- 侧栏新建或重命名只需填写名字；在地图可关联已有地点，或落针并命名。分区可在监测页切到「噪声」或「光污染」后设置，未设置也能保存地点。重命名和移动不改已有分区、记录与实验的归属。
- 地图以本机测量数据生成，不会自带示例噪声。按日期、时段和来源筛选有效 LAeq，不混入模拟、削波或其他指标。每个测点选择筛选内最后一条有效记录。热区只在采样覆盖内绘制；插值是估计，不是达标判断。
- 可做同日或跨日复测；同日时从当天较早的记录中选取最近一条符合条件的基线。前后比较要求同地点、同来源、相同采样时长及校准设置，显示「后减前」。现场声源、仪器、测量条件等仍需人工核对。对比只画差值测点，不对差值外推。
- 地图位置保存在既有地点坐标列中，新坐标是 WGS84 经/纬度，旧版未标记值和教学归一化坐标不被当作该校园位置。无定位权限、外部底图 SDK 或在线瓦片依赖。

## 构建并行安装的校园地图预览

`./gradlew -PecoCampusPreview=true assembleDebug` 生成独立预览包（`com.ecosense.app.preview.campus`），不会替换正式版或此前的 `com.ecosense.app.preview`。三个应用的本机数据相互独立。
