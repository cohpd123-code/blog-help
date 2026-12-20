package com.blogdoumi.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// 손으로 그린 선 아이콘 (선 2.0, 둥근 끝, 24dp). 외부 아이콘 묶음은 쓰지 않는다. 색은 Icon 의 tint 가 정한다.
object Ic {
    private fun icon(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(d), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()

    val plus = icon("plus", "M12 5v14M5 12h14")
    val back = icon("back", "M19 12H5M11 18l-6-6 6-6")
    val image = icon(
        "image",
        "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z" +
            "M7 8.5a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0z" + "M21 15l-5-5L5 21",
    )
    val send = icon("send", "M5 12h14M13 6l6 6-6 6")
    val x = icon("x", "M6 6l12 12M18 6L6 18")
    val check = icon("check", "M5 12l5 5 9-10")
    val cal = icon("cal", "M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM4 10h16M8 3v4M16 3v4")
    val copy = icon("copy", "M11 9h7a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z" + "M5 15V6a2 2 0 0 1 2-2h9")
    val down = icon("down", "M12 4v11M7 10l5 5 5-5M5 20h14")
    val out = icon("out", "M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5")
    val truck = icon(
        "truck",
        "M3 6h11v10H3zM14 10h4l3 3v3h-7" + "M5.2 18a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0-3.6 0z" +
            "M15.2 18a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0-3.6 0z",
    )
    val paste = icon("paste", "M8 4h8a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z" + "M9 4V3h6v1M9 10h6M9 14h6")
    val play = icon("play", "M8 5v14l11-7z")

    // 재설계에서 새로 그린 것
    val more = icon("more", "M11 5a1 1 0 1 0 2 0a1 1 0 1 0-2 0zM11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0zM11 19a1 1 0 1 0 2 0a1 1 0 1 0-2 0z")
    val help = icon(
        "help",
        "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0z" + "M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .8-1 1.5v.5" + "M12 17h.01",
    )
    val delete = icon("delete", "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3")
    val lock = icon("lock", "M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1zM8 11V7a4 4 0 0 1 8 0v4")
    val warn = icon("warn", "M12 3.5l9.5 16.5h-19zM12 10v4.5M12 17.2h.01")
    val info = icon("info", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0zM12 11v5.5M12 7.8h.01")
    val chevronDown = icon("chevronDown", "M6 9l6 6 6-6")
    val chat = icon("chat", "M4 5h16v11H9l-5 4z")
    val moon = icon("moon", "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z")
    val pin = icon("pin", "M12 21s-7-6.5-7-12a7 7 0 0 1 14 0c0 5.5-7 12-7 12zM9.5 9a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0z")
}
