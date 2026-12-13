package org.sm0ke.mbftools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal object ModCovers {
    private val queue = Semaphore(4)
    private val cache = object : android.util.LruCache<String, Bitmap>(10_000_000) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    suspend fun get(host: ComponentActivity, id: String, visible: () -> Boolean): Bitmap? {
        val url = withContext(Dispatchers.IO) {
            LiveMods.load(host.applicationContext).items[id]?.cover
        }?.takeIf { it.isNotEmpty() } ?: return null
        return queue.withPermit {
            if (!visible()) return@withPermit null
            cache.get(url) ?: withContext(Dispatchers.IO) {
                runCatching { decodeCover(questDownload(url, 3_000_000), 256) }.getOrNull()
            }?.also { cache.put(url, it) }
        }
    }
}

private fun decodeCover(bytes: ByteArray, maxEdge: Int): Bitmap? {
    val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opt)
    check(opt.outWidth in 1..8192 && opt.outHeight in 1..8192)
    opt.inJustDecodeBounds = false
    opt.inSampleSize = 1
    while (maxOf(opt.outWidth, opt.outHeight) / opt.inSampleSize > maxEdge) opt.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opt)
}

internal class StudioCards(private val host: QuestActivity) {
    private fun px(value: Int) = (value * host.resources.displayMetrics.density).toInt()
    private val queue = Semaphore(4)
    private val detailQueue = Semaphore(2)
    private val covers = object : android.util.LruCache<String, android.graphics.Bitmap>(12_000_000) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }
    fun label(parent: LinearLayout, title: String, size: Int = 16, bold: Boolean = false,
              color: String = "#ACB9CE", lines: Int = 6) = TextView(host).apply {
        text = title
        textSize = size.toFloat()
        setTextColor(Color.parseColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(px(3).toFloat(),1f)
        setPadding(0,px(3),0,px(5))
        parent.addView(this,LinearLayout.LayoutParams(-1,-2))
    }

    fun row(parent: LinearLayout) = LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=px(10) })
    }

    fun column(parent: LinearLayout, panel: Boolean=false, height: Int = -2) = LinearLayout(host).apply {
        orientation=LinearLayout.VERTICAL
        if (panel) {
            setBackgroundResource(R.drawable.studio_panel)
            setPadding(px(18),px(16),px(18),px(16))
        }
        parent.addView(this,LinearLayout.LayoutParams(0,if(height<0)height else px(height),1f)
            .apply { setMargins(px(5),0,px(5),0) })
    }

    fun panels(parent: LinearLayout): Pair<LinearLayout,LinearLayout> {
        val line=row(parent)
        line.gravity=Gravity.TOP
        line.layoutParams=LinearLayout.LayoutParams(-1,-1)
        return column(line,true,-1) to column(line,true,-1)
    }

    fun tile(parent: LinearLayout, name: String, detail: String, run: () -> Unit): LinearLayout {
        val box = LinearLayout(host).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.studio_tile)
            setPadding(px(15),px(10),px(15),px(10))
            setOnClickListener { run() }
        }
        parent.addView(box, LinearLayout.LayoutParams(-1,-2).apply {topMargin=px(10)})
        label(box,name,17,true,"#F4F6FF")
        label(box,detail,14)
        return box
    }

    fun <T> grid(parent: LinearLayout, items: List<T>, columns: Int, render: (LinearLayout,T)->Unit) {
        parent.removeAllViews()
        for (chunk in items.chunked(columns)) {
            val line=row(parent)
            for (item in chunk) render(column(line),item)
            repeat(columns-chunk.size) {column(line)}
        }
        if (items.isEmpty()) label(parent,"No matches found.")
    }

    private fun modArtwork(box: LinearLayout, id: String, name: String) {
        val icon = android.widget.FrameLayout(host).apply {
            setBackgroundResource(R.drawable.studio_tile)
            clipToOutline = true
        }
        val initials = TextView(host).apply {
            text = name.filter { it.isUpperCase() }.take(2).ifBlank { name.take(2).uppercase() }
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#80F0D2"))
            gravity = Gravity.CENTER
        }
        icon.addView(initials)
        box.addView(icon, LinearLayout.LayoutParams(px(66),px(60)).apply { marginEnd = px(9) })
        host.lifecycleScope.launch {
            val bitmap = ModCovers.get(host, id) { icon.isAttachedToWindow } ?: return@launch
            if (!icon.isAttachedToWindow) return@launch
            icon.removeAllViews()
            icon.addView(ImageView(host).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bitmap)
            })
        }
    }

    fun installButton(parent: LinearLayout, installed: Boolean, click: (Button) -> Unit) =
        Button(host, null, android.R.attr.borderlessButtonStyle).apply {
            isAllCaps = false
            textSize = 15f
            setPadding(px(16),0,px(16),0)
            setBackgroundResource(R.drawable.chat_launch)
            setTextColor(Color.parseColor("#072922"))
            installState(installed)
            setOnClickListener { click(this) }
            parent.addView(this, LinearLayout.LayoutParams(-2,px(44)))
        }

    fun Button.installState(installed: Boolean) {
        isEnabled = !installed
        alpha = if (installed) 0.5f else 1f
        text = host.getString(if (installed) R.string.catalog_installed else R.string.catalog_install)
    }

    fun mapActions(box: LinearLayout, installed: Boolean, details: () -> Unit, install: (Button) -> Unit): Button {
        val line = row(box)
        line.addView(Button(host, null, android.R.attr.borderlessButtonStyle).apply {
            isAllCaps = false
            setText(R.string.catalog_details)
            textSize = 15f
            setTextColor(Color.parseColor("#F4F6FF"))
            setBackgroundResource(R.drawable.studio_tile)
            setOnClickListener { details() }
        }, LinearLayout.LayoutParams(0,px(44),1f).apply { marginEnd = px(8) })
        return installButton(line,installed,install).apply {
            layoutParams = LinearLayout.LayoutParams(0,px(44),1f)
        }
    }

    fun listing(box: LinearLayout, mod: ModListing, installed: Boolean, onInstall: (Button) -> Unit) {
        box.setBackgroundResource(R.drawable.studio_panel)
        box.setPadding(px(16),px(14),px(16),px(12))
        val header = row(box)
        modArtwork(header,mod.id,mod.name)
        val title = column(header)
        label(title,mod.name,17,true,"#F4F6FF",1)
        label(title,mod.author,14,lines=1)
        label(box,mod.description.ifBlank { "Beat Saber 1.40.8" },15,lines=2).minLines = 2
        val footer = row(box)
        (footer.layoutParams as LinearLayout.LayoutParams).apply { topMargin = px(6); bottomMargin = 0 }
        val version = "v${mod.version}" + if (mod.recommended) "  ·  Recommended" else ""
        label(column(footer),version,14,lines=2)
        installButton(footer,installed,onInstall)
    }

    fun mod(box: LinearLayout, id: String, name: String, version: String, enabled: Boolean, onTap: ()->Unit) {
        box.orientation=LinearLayout.HORIZONTAL
        box.gravity=Gravity.CENTER_VERTICAL
        box.setPadding(px(12),px(11),px(12),px(11))
        box.setBackgroundResource(R.drawable.studio_panel)
        modArtwork(box,id,name)
        val info=column(box)
        label(info,name,16,true,"#F4F6FF",1)
        label(info,version,14,lines=1)
        val toggle=android.widget.Switch(host).apply {
            isChecked=enabled
            isClickable=false
            isFocusable=false
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                thumbTintList=android.content.res.ColorStateList.valueOf(Color.parseColor(if(enabled)"#80F0D2" else "#ACB9CE"))
            }
        }
        box.addView(toggle)
        box.setOnClickListener { onTap() }
    }

    fun download(box: LinearLayout, item: CatalogItem, onTap: ()->Unit) {
        val preview = cover(box,item)
        box.addOnLayoutChangeListener { _,left,_,right,_,oldLeft,_,oldRight,_ ->
            val width = right - left
            if (width > 0 && width != oldRight - oldLeft) {
                preview.layoutParams = preview.layoutParams.apply { height = width * 121 / 280 }
            }
        }
        label(box,item.displayTitle,16,true,"#F4F6FF",1).setPadding(0,px(9),0,0)
        label(box,item.subtitle.ifBlank {"Download"},14,lines=1)
        box.setOnClickListener { onTap() }
    }

    fun cover(box: LinearLayout, item: CatalogItem, detail: Boolean = false): android.view.View {
        val image=ImageView(host).apply {
            scaleType=if (detail) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            setBackgroundResource(R.drawable.studio_panel)
            clipToOutline=true
        }
        val preview = android.widget.FrameLayout(host).apply {
            setBackgroundResource(R.drawable.studio_panel)
            clipToOutline = true
        }
        val fallback = TextView(host).apply {
            text = if (detail) "Preview unavailable" else item.kind.name
            setTextColor(Color.parseColor("#ACB9CE"))
            gravity = Gravity.CENTER
        }
        preview.addView(fallback, android.widget.FrameLayout.LayoutParams(-1,-1))
        image.background = null
        preview.addView(image, android.widget.FrameLayout.LayoutParams(-1,-1))
        if (item.unverified) preview.addView(TextView(host).apply {
            text = "Unverified"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(px(9),px(4),px(9),px(4))
            setBackgroundResource(R.drawable.studio_panel)
        }, android.widget.FrameLayout.LayoutParams(-2,-2,Gravity.END or Gravity.BOTTOM).apply {
            marginEnd = px(8); bottomMargin = px(8)
        })
        box.addView(preview,LinearLayout.LayoutParams(-1,if (detail) -1 else px(116)))
        if (!item.cover.startsWith("https://") || runCatching { java.net.URI(item.cover).host }.getOrNull()
            !in setOf("cdn.beatsaver.com","cfcdn.beatsaver.com","r2cdn.beatsaver.com","beatmods.com")) return preview
        covers.get(item.cover)?.let {
            fallback.visibility = android.view.View.GONE
            image.setImageBitmap(it)
            return preview
        }
        if (detail) fallback.text = "Loading preview…"
        host.lifecycleScope.launch {
            kotlinx.coroutines.yield()
            val bitmap = (if (detail) detailQueue else queue).withPermit {
                if (box.parent == null) return@launch
                withContext(Dispatchers.IO) {
                    runCatching {
                        decodeCover(questDownload(item.cover, 12_000_000), 640)
                    }.getOrNull()
                }
            }
            if (bitmap!=null) {
                covers.put(item.cover, bitmap)
                fallback.visibility = android.view.View.GONE
                image.setImageBitmap(bitmap)
            } else if (detail) fallback.text = "Preview unavailable"
        }
        return preview
    }
}
