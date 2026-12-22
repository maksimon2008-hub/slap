package studio.slap

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SessionTest {
    @Test fun launchConfirmEditAndRecover() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val files=ProjectFiles(context)
        val dir=File(context.cacheDir,uid()).apply{mkdirs()}
        val s=Song("Сессия",bpm=167).lane(1){it.copy(clips=listOf(Clip("take.wav","Фраза",0,800)))}
        WavWriter(File(dir,"take.wav"),1).use{it.write(ShortArray(800){it.toShort()},800)}
        @Suppress("DEPRECATION")
        val send=files.share(s,dir).getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val launch=Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setDataAndType(send.projectUri(),Portable.MIME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(launch).use { scenario->
            fun await(condition:(Studio)->Boolean) {
                repeat(150) {
                    var ok=false
                    scenario.onActivity { ok=it.studio.busy==null && condition(it.studio) }
                    if(ok) return
                    Thread.sleep(100)
                }
                fail("Не дождались изменения состояния студии")
            }
            await { it.panel==Panel.IMPORT_PROJECT }
            scenario.onActivity { assertNull(it.studio.song);it.studio.acceptProject() }
            await { it.song?.bpm==167 && it.assets.size==1 }
            scenario.onActivity { it.studio.manual() }
            await { it.revisions.size==1 }
            scenario.onActivity {
                val st=it.studio
                st.choice=st.revisions.first()
                st.commit(st.song!!.copy(bpm=120))
                st.restoreCopy(false)
            }
            await { it.song?.bpm==167 && it.assets.size==1 }
            scenario.onActivity { it.studio.refreshHistory(Panel.HISTORY) }
            await { it.revisions.any{row->row.reason==Reason.SAFETY} }
        }
        dir.deleteRecursively()
    }
}
