package app.nestro.ui

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry

/**
 * P0 #1 首开门控测试夹具：首开页（设计图 06）落地后，完整应用测试须先把 first_run_done_v1 置 true，
 * 否则 Crossfade 永远停在首开页、主界面永不出现（#1806：22 项 instrumented 失败同款根因）。
 * 用 commit() 同步落盘，保证 MainActivity / NestroApp 组合前已生效。
 */
object FirstRunGateFixtures {
    fun seedFirstRunDone() {
        InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("nestro_local", Context.MODE_PRIVATE)
            .edit().putBoolean("first_run_done_v1", true).commit()
    }
}
