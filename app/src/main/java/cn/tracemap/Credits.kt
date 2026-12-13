package cn.tracemap

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler

@Composable fun PreferencesCard(d:Dashboard){
 val manager=remember(d.notificationVersion){d.app.getSystemService(NotificationManager::class.java)}
 Group{
  Text("后台检测",style=MaterialTheme.typography.titleMedium)
  Toggle("优先使用焦点通知",d.focusMode){d.focusMode=it;d.service?.refresh(true);d.prefs.edit().putBoolean("promote",it).apply()}
  Text(when{
   !manager.areNotificationsEnabled()->"系统通知未开启"
   !d.focusMode->"普通通知 · 显示实时进度，可直接停止"
   isMi()->"小米焦点通知需要系统和厂商授权，未获支持时显示普通通知"
   Build.VERSION.SDK_INT>=36&&runCatching{manager.canPostPromotedNotifications()}.getOrDefault(false)->"已允许申请 Android 实时更新，展示由系统决定"
   else->"当前使用普通通知。Android 16 及以上可申请实时更新，小米设备另需厂商支持。"
  },style=MaterialTheme.typography.bodySmall)
  Row{
   TextButton({runCatching{d.app.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,d.app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}}){Text("系统通知设置")}
   TextButton({d.licenses=true}){Text("开源项目")}
  }
 }
}
@Composable fun Credits(d:Dashboard){
 val links=LocalUriHandler.current
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Heading("开源项目"){TextButton({d.licenses=false}){Text("返回设置")}}
  for((name,description,url) in listOf(
   Triple("AndroidX · Jetpack Compose","Activity、Core、Compose UI、Material 3 和 Material Icons · Apache 2.0","https://android.googlesource.com/platform/frameworks/support/"),
   Triple("Kotlin","语言和标准库 · Apache 2.0","https://github.com/JetBrains/kotlin"),
   Triple("kotlinx.coroutines","异步任务与地图渲染 · Apache 2.0","https://github.com/Kotlin/kotlinx.coroutines"),
   Triple("Natural Earth","基础地图 · 公有领域","https://www.naturalearthdata.com/"),
   Triple("OpenStreetMap","街道图 © OpenStreetMap 贡献者 · ODbL","https://www.openstreetmap.org/copyright"),
   Triple("DB-IP ASN Lite","可选双栈网络归属 · CC BY 4.0","https://db-ip.com/db/download/ip-to-asn-lite"),
   Triple("DB-IP City Lite","可选城市数据 · CC BY 4.0","https://db-ip.com/db/download/ip-to-city-lite"),
   Triple("ISPIP · 苍狼山庄","可选大陆网段 · IPNetDB / APNIC","https://ispip.clang.cn/"),
   Triple("ipwho.is","在线定位服务","https://ipwho.is/"),
   Triple("Loyalsoldier/geoip","兼容 2.6 旧网段包 · CC BY-SA 4.0","https://github.com/Loyalsoldier/geoip")
  )){
   Surface(onClick={runCatching{links.openUri(url)}},shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerLow){
    Column(Modifier.fillMaxWidth().padding(16.dp)){
     Text(name,style=MaterialTheme.typography.titleMedium)
     Text(description,style=MaterialTheme.typography.bodySmall)
     Text(url,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
    }
   }
  }
 }
}
