# amap-search-9.7.1-nocore.jar 来源与处理

- 来源：Maven Central `com.amap.api:search:9.7.1` 的 `search-9.7.1.jar`（778,848 B）。
- 处理：仅删除与 `com.amap.api:3dmap:10.0.600` 重复的 2 个类条目：
  - `com/amap/apis/utils/core/api/AMapUtilCoreApi.class`
  - `com/amap/apis/utils/core/api/NetProxy.class`
- 原因：3dmap 10.0.600 已内置同名类（`javap -p` 比对签名完全一致：`NetProxy.onHostProxy(String,String)`，`AMapUtilCoreApi.setNetProxy/getNetProxy/setCollectInfoEnable`），
  两个 aar/jar 同时参与打包会触发 AGP `checkReleaseDuplicateClasses` 失败。剔除后搜索 SDK 使用 3dmap 自带的同名类。
- 复现：
  ```
  jar xf search-9.7.1.jar
  rm com/amap/apis/utils/core/api/AMapUtilCoreApi.class com/amap/apis/utils/core/api/NetProxy.class
  jar cf amap-search-9.7.1-nocore.jar .
  ```
- 用途：`HomeLocationStore.reverseGeocode`（高德 `GeocodeSearch.getFromLocation` 逆地理编码），仅在用户自填高德 Android Key 并同意「首页地址解析」后调用。
- 许可：高德开放平台 SDK 许可协议（见仓库 `THIRD_PARTY_NOTICES.txt`）。
