package com.yagay.YFloat

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Original Paddle inference library, with host-granted document import and no plugin storage permission. */
object LocalPaddlePort {
    private val io=ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,ArrayBlockingQueue(4))
    private val models=mapOf("det" to "det.onnx","rec" to "rec.onnx","config" to "inference.yml")
    fun interface Callback { fun result(ok:Boolean, text:String) }
    private fun base(context:Context)=File(context.filesDir,"offline-paddle").apply{mkdirs()}
    private fun prefs(context:Context)=context.getSharedPreferences("paddle_model_selection",Context.MODE_PRIVATE)
    private fun checkedDirectory(context:Context,relative:String):File{
        require(relative.isEmpty()||relative.matches(Regex("downloaded/(tiny|small|medium|mobile)/[0-9a-f]{32}")))
        val base=base(context).canonicalFile
        val directory=if(relative.isEmpty())base else File(base,relative).canonicalFile
        require(directory.toPath().startsWith(base.toPath()))
        return directory
    }
    private fun directory(context:Context)=checkedDirectory(context,prefs(context).getString("active","")?:"")
    private fun complete(directory:File)=models.values.all{File(directory,it).let{f->f.isFile&&f.length()>0}}
    @JvmStatic fun ready(context:Context):Boolean=runCatching{complete(directory(context))}.getOrDefault(false)
    @JvmStatic fun activeModel(context:Context):String=prefs(context).getString("active","")?.split('/')?.getOrNull(1)?:"manual"
    private fun digest(file:File):String{
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{input->val bytes=ByteArray(65536);while(true){val n=input.read(bytes);if(n<0)break;md.update(bytes,0,n)}}
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    private fun verify(directory:File):Boolean=runCatching{
        if(!complete(directory))return@runCatching false
        val manifest=JSONObject(File(directory,"integrity.json").readText())
        models.all{(slot,name)->val f=File(directory,name);val metadata=manifest.getJSONObject(slot)
            f.length()==metadata.getLong("bytes")&&digest(f)==metadata.getString("sha256")}
    }.getOrDefault(false)
    @JvmStatic fun selectModel(context:Context,key:String,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            ModelCatalog.find(key)
            val relative=prefs(app).getString("model."+key,"")?:""
            require(relative.isNotEmpty()&&verify(checkedDirectory(app,relative))){"Model absent or corrupted"}
            require(prefs(app).edit().putString("active",relative).commit())
            "已切换模型："+key
        }
    }
    @JvmStatic fun selectManual(context:Context,cb:Callback){
        val app=context.applicationContext
        submit(cb){require(complete(base(app)));require(prefs(app).edit().putString("active","").commit());"已切换手动导入模型"}
    }
    @JvmStatic fun installBundle(context:Context,key:String,payload:String,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            val spec=ModelCatalog.find(key)
            val minimums=mapOf("det" to spec.detMin(),"rec" to spec.recMin(),"config" to 4000L)
            val maximums=mapOf("det" to spec.detMax(),"rec" to spec.recMax(),"config" to 8L*1024*1024)
            val relative="downloaded/"+key+"/"+UUID.randomUUID().toString().replace("-","")
            val destination=checkedDirectory(app,relative);require(destination.mkdirs())
            var activated=false
            try{
                val manifest=JSONObject();val files=JSONArray(payload);require(files.length()==models.size)
                for(i in 0 until files.length()){
                    val item=files.getJSONObject(i);val slot=item.getString("slot");val name=models[slot]?:error("Unknown slot")
                    require(!manifest.has(slot))
                    val uri=Uri.parse(item.getString("uri"));require(uri.scheme=="content")
                    val dest=File(destination,name);val expected=item.getLong("bytes");val hash=item.getString("sha256")
                    require(expected in minimums.getValue(slot)..maximums.getValue(slot)&&hash.matches(Regex("[0-9a-f]{64}")))
                    app.contentResolver.openInputStream(uri)?.use{input->
                        java.io.FileOutputStream(dest).use{output->
                            val b=ByteArray(65536);var length=0L
                            while(true){val n=input.read(b);if(n<0)break;length+=n;require(length<=expected);output.write(b,0,n)}
                            require(length==expected);output.fd.sync()
                        }
                    }?:error("Asset unavailable")
                    require(digest(dest)==hash){"Checksum mismatch"}
                    manifest.put(slot,JSONObject().put("bytes",expected).put("sha256",hash))
                }
                java.io.FileOutputStream(File(destination,"integrity.json")).use{out->out.write(manifest.toString().toByteArray(Charsets.UTF_8));out.fd.sync()}
                require(verify(destination))
                val old=prefs(app).getString("model."+key,"")?:""
                require(prefs(app).edit().putString("model."+key,relative).putString("active",relative).commit())
                activated=true
                if(old.isNotEmpty()&&old!=relative)runCatching{checkedDirectory(app,old).deleteRecursively()}
                "模型下载、校验并启用："+key
            }finally{if(!activated)destination.deleteRecursively()}
        }
    }
    @JvmStatic fun importModel(context:Context,kind:String,uri:String,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            val model=models[kind]?:error("Unknown model slot")
            val limit=if(kind=="config")8L*1024*1024 else 512L*1024*1024
            val dir=base(app);val temp=File.createTempFile("import-",".tmp",dir)
            try{
                val source=Uri.parse(uri);require(source.scheme=="content")
                app.contentResolver.openInputStream(source)?.use{input->
                    temp.outputStream().use{output->
                        val bytes=ByteArray(65536);var size=0L
                        while(true){val n=input.read(bytes);if(n<0)break;size+=n;require(size<=limit){"Model too large"};output.write(bytes,0,n)}
                        require(size>0){"Empty model"}
                    }
                }?:error("Document unavailable")
                Files.move(temp.toPath(),File(dir,model).toPath(),StandardCopyOption.REPLACE_EXISTING)
                if(complete(dir))prefs(app).edit().putString("active","").apply()
                "Model imported: "+kind
            }finally{temp.delete()}
        }
    }
    @JvmStatic fun recognize(context:Context,uri:String,cb:Callback)=recognizeRegion(context,uri,0f,0f,1f,1f,cb)
    @JvmStatic fun recognizeRegion(context:Context,uri:String,left:Float,top:Float,right:Float,bottom:Float,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            require(ready(app)){"Import detector, recognizer and YAML models first"}
            val active=directory(app)
            if(active!=base(app).canonicalFile)require(verify(active)){"Downloaded model integrity failed"}
            val source=Uri.parse(uri);require(source.scheme=="content")
            val resolver=app.contentResolver
            val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            resolver.openInputStream(source)?.use{BitmapFactory.decodeStream(it,null,options)}
            require(options.outWidth>0&&options.outHeight>0){"Invalid image"}
            var factor=1
            while(options.outWidth/factor>4096||options.outHeight/factor>4096||(options.outWidth.toLong()/factor)*(options.outHeight.toLong()/factor)>12_000_000)factor*=2
            val bitmap=resolver.openInputStream(source)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=factor})}?:error("Image decode failed")
            var crop:android.graphics.Bitmap?=null
            try{
                require(listOf(left,top,right,bottom).all{it.isFinite()&&it in 0f..1f}&&left<right&&top<bottom)
                val bounds=CropMath.viewRectFloorCeil(left*10000,top*10000,right*10000,bottom*10000,bitmap.width,bitmap.height,10000,10000)
                val selected=if(bounds.width()==bitmap.width&&bounds.height()==bitmap.height)bitmap else android.graphics.Bitmap.createBitmap(bitmap,bounds.left,bounds.top,bounds.width(),bounds.height()).also{crop=it}
                runBlocking{
                    val dir=directory(app)
                    val engine=PaddleOCR.create(app,PaddleOCRConfig(),EngineConfig(),File(dir,"det.onnx").absolutePath,
                        File(dir,"rec.onnx").absolutePath,File(dir,"inference.yml").absolutePath)
                    try{engine.recognize(selected).results.joinToString("\n"){it.text}}finally{engine.release()}
                }
            }finally{crop?.let{if(it!==bitmap)it.recycle()};bitmap.recycle()}
        }
    }
    /** Bounded native multi-page OCR. Copy SAF source privately because PDF rendering needs seek. */
    @JvmStatic fun recognizePdf(context:Context,uri:String,first:Int,count:Int,cb:Callback){
        val app=context.applicationContext
        submit(cb){
            require(first>=1&&count in 1..10){"Select at most ten pages"}
            require(ready(app)){"Models unavailable"}
            val dir=directory(app)
            if(dir!=base(app).canonicalFile)require(verify(dir)){"Downloaded model integrity failed"}
            val source=Uri.parse(uri);require(source.scheme=="content")
            val temp=File.createTempFile("pdf-ocr-",".pdf",app.cacheDir)
            try{
                app.contentResolver.openInputStream(source)?.use{input->
                    temp.outputStream().use{out->
                        val b=ByteArray(64*1024);var total=0L
                        while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=64L*1024*1024);out.write(b,0,n)}
                    }
                }?:error("PDF unavailable")
                val fd=android.os.ParcelFileDescriptor.open(temp,android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                val pdf=try{android.graphics.pdf.PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
                pdf.use{renderer->
                    require(first<=renderer.pageCount)
                    val end=minOf(renderer.pageCount.toLong(),first.toLong()+count-1).toInt()
                    runBlocking{
                        val engine=PaddleOCR.create(app,PaddleOCRConfig(),EngineConfig(),File(dir,"det.onnx").absolutePath,
                            File(dir,"rec.onnx").absolutePath,File(dir,"inference.yml").absolutePath)
                        try{
                            val text=StringBuilder()
                            for(pageNumber in first..end){
                                renderer.openPage(pageNumber-1).use{page->
                                    require(page.width>0&&page.height>0)
                                    val scale=minOf(2.0,2400.0/maxOf(page.width,page.height))
                                    val width=maxOf(1,(page.width*scale).toInt());val height=maxOf(1,(page.height*scale).toInt())
                                    val image=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
                                    try{
                                        image.eraseColor(android.graphics.Color.WHITE)
                                        val matrix=android.graphics.Matrix().apply{setScale(width.toFloat()/page.width,height.toFloat()/page.height)}
                                        page.render(image,null,matrix,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        val recognized=engine.recognize(image).results.joinToString("\n"){it.text}
                                        require(text.length+recognized.length<=120000){"OCR output limit"}
                                        text.append("—— 第 ").append(pageNumber).append(" 页 ——\n").append(recognized).append("\n\n")
                                    }finally{image.recycle()}
                                }
                            }
                            text.toString()
                        }finally{engine.release()}
                    }
                }
            }finally{temp.delete()}
        }
    }
    private fun submit(cb:Callback,block:()->String){
        try{io.execute{
            try{cb.result(true,block())}catch(e:Exception){cb.result(false,e.javaClass.simpleName)}
            catch(e:LinkageError){cb.result(false,e.javaClass.simpleName)}
        }}catch(e:java.util.concurrent.RejectedExecutionException){cb.result(false,"BUSY")}
    }
}
