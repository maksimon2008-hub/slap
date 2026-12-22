package studio.slap

import android.content.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class IntentTest {
    @Test fun shareAndReopen() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val data=ProjectFiles(context)
        val dir=File(context.cacheDir,uid()).apply{mkdirs()}
        val song=Song("Проект 167",bpm=167)
        val sample=File(dir,"source.wav")
        WavWriter(sample,1).use{it.write(ShortArray(9600){i->(i%512).toShort()},9600)}
        val raw=Decoder(context.contentResolver).import(android.net.Uri.fromFile(sample),dir)
        val s=song.lane(0){it.copy(clips=listOf(raw.first))}
        @Suppress("DEPRECATION")
        val send=data.share(s,dir).getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val uri=send.projectUri()!!
        assertEquals("content",uri.scheme)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        fun checkIntent(i:Intent) {
            assertTrue(context.packageManager.queryIntentActivities(i.setPackage(context.packageName),0)
                .any{it.activityInfo.name==MainActivity::class.java.name})
        }
        checkIntent(send)
        for(type in listOf(Portable.MIME,"application/octet-stream","application/zip")) {
            val view=Intent(Intent.ACTION_VIEW).setDataAndType(uri,type)
            checkIntent(view)
            assertEquals(uri,view.projectUri())
        }
        val staged=data.read(uri)
        assertEquals(s,staged.song)
        assertArrayEquals(File(dir,raw.first.file).readBytes(),File(staged.dir,raw.first.file).readBytes())
        staged.dir.deleteRecursively()
        dir.deleteRecursively()
    }
}
