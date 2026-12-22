package studio.slap

import android.content.*
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File

fun projectName(name:String)=name.map { if(it.isLetterOrDigit() || it in " -_()") it else '_' }
    .joinToString("").trim().take(56).ifBlank{"SLAP"}+".slap"

@Suppress("DEPRECATION")
fun Intent.projectUri():Uri?=when(action) {
    Intent.ACTION_VIEW -> data
    Intent.ACTION_SEND -> getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        ?:clipData?.takeIf{it.itemCount>0}?.getItemAt(0)?.uri
    else -> null
}

class ProjectFiles(val context:Context) {
    val work=File(context.filesDir,"transfer")
    private val shares=File(context.cacheDir,"shared-projects")
    private val resolver=context.contentResolver
    fun clean() {
        work.deleteRecursively()
        shares.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>86400000L}
            ?.forEach{it.deleteRecursively()}
    }
    fun read(uri:Uri):Staged {
        ensure(uri.scheme=="content","Откройте .slap через системный выбор файлов")
        val name=runCatching {
            resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
                if(it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()?:uri.lastPathSegment
        ensure(name?.endsWith(".slap",true)==true,"Выберите файл с расширением .slap")
        work.mkdirs()
        val tmp=File(work,uid()+".part")
        try {
            val input=resolver.openInputStream(uri)?:throw ProjectError("Скачайте файл и откройте его снова")
            input.use { Portable.receive(it,tmp) }
            return Portable.unpack(tmp,work)
        } finally {tmp.delete()}
    }
    fun export(s:Song,dir:File,uri:Uri) {
        val tmp=File(work,uid()+".slap")
        try {
            Portable.write(s,dir,tmp)
            val output=resolver.openOutputStream(uri,"wt")?:throw ProjectError("Нет доступа к выбранной папке")
            output.use{out->tmp.inputStream().use{it.copyTo(out,131072)}}
        } finally {tmp.delete()}
    }
    fun share(s:Song,dir:File):Intent {
        val f=File(File(shares,uid()),projectName(s.name))
        Portable.write(s,dir,f)
        val uri=FileProvider.getUriForFile(context,context.packageName+".projects",f)
        return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type=Portable.MIME
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData=ClipData.newUri(resolver,f.name,uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },"Отправить проект")
    }
}
