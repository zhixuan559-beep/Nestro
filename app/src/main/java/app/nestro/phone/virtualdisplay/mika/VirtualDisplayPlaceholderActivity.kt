package app.nestro.phone.virtualdisplay.mika

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 第17轮①虚拟屏占位页：建会话后立刻在虚拟屏启动它，空屏才有窗口合成、
 * ImageReader 才出真帧（旧版空屏无内容，小窗永远「等待虚拟屏画面…」）。
 * 打开目标应用后它退到后台；会话关闭随虚拟屏一起销毁。
 * 单色、无人物形象、文案说人话。只经助手显式组件 + launchDisplayId 启动，
 * manifest 里 exported=false，不进桌面、不进最近任务。
 */
class VirtualDisplayPlaceholderActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(48, 48, 48, 48)
        }
        column.addView(TextView(this).apply {
            text = "小轩准备好了"
            textSize = 22f
            setTextColor(Color.rgb(0x11, 0x11, 0x11))
            gravity = Gravity.CENTER
        })
        column.addView(TextView(this).apply {
            text = "马上开始操作"
            textSize = 14f
            setTextColor(Color.rgb(0x66, 0x66, 0x66))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        })
        setContentView(column)
    }

    companion object {
        /** 助手 startComponent 用的显式组件类名（包名由控制器传自家包名）。 */
        const val CLASS_NAME =
            "app.nestro.phone.virtualdisplay.mika.VirtualDisplayPlaceholderActivity"
    }
}
