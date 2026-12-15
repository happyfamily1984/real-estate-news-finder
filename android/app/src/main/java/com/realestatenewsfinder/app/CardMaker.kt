package com.realestatenewsfinder.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 스레드용 카드 이미지 (1080×1350, 4:5). 기사 화면을 캡처하지 않고 직접 그림:
 *  1장: 표지 (주제 · 큰 제목 · 매체명 · 날짜)
 *  2장~: 핵심 정리 ("항목: 내용" 줄. 항목은 강조색)
 */
object CardMaker {
    const val W = 1080
    const val H = 1350
    private const val PAD = 84f
    private const val MAX_POINTS_PER_CARD = 6

    private const val NAVY = 0xFF0F1B3D.toInt()
    private const val BLUE = 0xFF2563EB.toInt()
    private const val SKY = 0xFF8FB6FF.toInt()
    private const val INK = 0xFF111827.toInt()
    private const val GRAY = 0xFF6B7280.toInt()
    private const val PAPER = 0xFFF7F9FC.toInt()

    /**
     * mark: 직접 만든 카드에 넣는 워터마크 (기사 머리 캡처에는 넣지 않음).
     * design: 카드 디자인 번호. 색 묶음 · 표지 꼴 · 정리 카드 꼴이 이 번호로 정해짐 (같은 번호면 같은 디자인)
     */
    data class Meta(val tag: String, val sourceName: String, val time: Long, val mark: Watermark.Mark = Watermark.Mark("", ""), val design: Int = 0)

    private fun paint(size: Float, color: Int, bold: Boolean = true) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }

    /**
     * 낱말 단위 줄바꿈: 한글은 그냥 두면 낱말 중간에서 끊기므로("축/소") 띄어쓰기에서만 줄을 바꿈.
     * 한 낱말이 한 줄보다 길 때만 글자 단위로 나눔. measure는 글자 폭을 재는 함수 (테스트용으로 분리)
     */
    fun wrapWords(text: String, width: Float, measure: (String) -> Float): String {
        val out = StringBuilder()
        for ((n, para) in text.split('\n').withIndex()) {
            if (n > 0) out.append('\n')
            var line = ""
            for (word in para.split(' ').filter { it.isNotEmpty() }) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (measure(candidate) <= width) { line = candidate; continue }
                if (line.isNotEmpty()) { out.append(line).append('\n'); line = "" }
                var rest = word
                while (measure(rest) > width && rest.length > 1) { // 아주 긴 낱말
                    var cut = rest.length - 1
                    while (cut > 1 && measure(rest.substring(0, cut)) > width) cut--
                    out.append(rest, 0, cut).append('\n'); rest = rest.substring(cut)
                }
                line = rest
            }
            out.append(line)
        }
        return out.toString()
    }

    private fun layout(text: CharSequence, p: TextPaint, width: Int, spacing: Float = 1.22f): StaticLayout {
        val wrapped = wrapWords(text.toString(), width.toFloat()) { p.measureText(it) }
        // 강조색(항목 이름)은 맨 앞 구간이라 줄바꿈 뒤에도 위치가 같음
        val styled: CharSequence = if (text is Spanned) SpannableString(wrapped).also { s ->
            text.getSpans(0, text.length, ForegroundColorSpan::class.java).forEach { sp ->
                s.setSpan(ForegroundColorSpan(sp.foregroundColor), text.getSpanStart(sp), minOf(text.getSpanEnd(sp), s.length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else wrapped
        return StaticLayout.Builder.obtain(styled, 0, styled.length, p, width + 4)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, spacing).setIncludePad(false).build()
    }

    /** 높이(maxH)와 줄 수(maxLines) 안에 들어갈 때까지 글자 크기를 줄임 */
    private fun fit(text: CharSequence, p: TextPaint, width: Int, maxH: Float, maxLines: Int, minSize: Float): StaticLayout {
        var l = layout(text, p, width)
        while ((l.height > maxH || l.lineCount > maxLines) && p.textSize > minSize) {
            p.textSize -= 4f
            l = layout(text, p, width)
        }
        return l
    }

    private fun Canvas.draw(l: StaticLayout, x: Float, y: Float) { save(); translate(x, y); l.draw(this); restore() }

    private fun date(t: Long) = SimpleDateFormat("yyyy.M.d", Locale.KOREA).format(Date(t))

    /** 색 묶음: deep·deep2 = 어두운 바탕(그라데이션), accent = 강조색(흰 글씨가 올라가도 읽힘), light = 어두운 바탕 위 강조, paper·ink = 밝은 바탕과 글씨 */
    data class Theme(val deep: Int, val deep2: Int, val accent: Int, val light: Int, val paper: Int, val ink: Int)

    val THEMES = listOf(
        Theme(NAVY, 0xFF1E3A8A.toInt(), BLUE, SKY, PAPER, INK), // 남색
        Theme(0xFF0B3B2E.toInt(), 0xFF14532D.toInt(), 0xFF15803D.toInt(), 0xFF86EFAC.toInt(), 0xFFF4FAF6.toInt(), 0xFF10231B.toInt()), // 숲
        Theme(0xFF3B0A1E.toInt(), 0xFF7F1D1D.toInt(), 0xFFBE123C.toInt(), 0xFFFDA4AF.toInt(), 0xFFFFF7F8.toInt(), 0xFF2A0F17.toInt()), // 와인
        Theme(0xFF18181B.toInt(), 0xFF3F3F46.toInt(), 0xFFEA580C.toInt(), 0xFFFDBA74.toInt(), 0xFFFAFAF9.toInt(), 0xFF1C1917.toInt()), // 숯 + 주황
        Theme(0xFF2E1065.toInt(), 0xFF5B21B6.toInt(), 0xFF7C3AED.toInt(), 0xFFC4B5FD.toInt(), 0xFFF8F6FF.toInt(), 0xFF1E1B3A.toInt()), // 보라
        Theme(0xFF083344.toInt(), 0xFF0E7490.toInt(), 0xFF0891B2.toInt(), 0xFF67E8F9.toInt(), 0xFFF2FBFD.toInt(), 0xFF0B2530.toInt()), // 청록
        Theme(0xFF111111.toInt(), 0xFF2B2B2B.toInt(), 0xFFB7892F.toInt(), 0xFFF2C24B.toInt(), 0xFFFBF8F1.toInt(), 0xFF1A1A1A.toInt()), // 검정 + 금색
        Theme(0xFF3A2618.toInt(), 0xFF6B4226.toInt(), 0xFFA16207.toInt(), 0xFFFCD34D.toInt(), 0xFFFBF7F0.toInt(), 0xFF2B1D12.toInt()), // 흙색
        Theme(0xFF0F172A.toInt(), 0xFF334155.toInt(), 0xFFDC2626.toInt(), 0xFFFCA5A5.toInt(), 0xFFF8FAFC.toInt(), 0xFF0F172A.toInt()), // 회청 + 빨강
        Theme(0xFF1E1B4B.toInt(), 0xFF312E81.toInt(), 0xFF059669.toInt(), 0xFF6EE7B7.toInt(), 0xFFF5F7FF.toInt(), 0xFF1E1B4B.toInt()), // 남보라 + 민트
    )
    const val COVERS = 5
    const val POINT_STYLES = 4

    /** 디자인 번호 → (색 묶음, 표지 꼴, 정리 카드 꼴). 번호가 하나만 달라도 세 가지가 따로 섞이게 */
    fun design(d: Int): Triple<Int, Int, Int> {
        val r = java.util.Random(d.toLong() * 7919L + 13L)
        return Triple(r.nextInt(THEMES.size), r.nextInt(COVERS), r.nextInt(POINT_STYLES))
    }

    /** "항목: 내용"이면 (항목, 내용), 아니면 (null, 줄 전체) */
    fun splitPoint(line: String): Pair<String?, String> {
        val i = line.indexOf(':').takeIf { it in 1..12 } ?: line.indexOf('：').takeIf { it in 1..12 } ?: return null to line.trim()
        return line.substring(0, i).trim() to line.substring(i + 1).trim()
    }

    /** "항목: 내용" 형식이면 항목만 강조색으로 */
    private fun pointText(line: String, color: Int = BLUE): CharSequence {
        val i = line.indexOf(':').takeIf { it in 1..10 } ?: line.indexOf('：').takeIf { it in 1..10 } ?: return line
        return SpannableString(line).apply { setSpan(ForegroundColorSpan(color), 0, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** 표지는 네이버 블로그 목록(가운데 정사각형만 보임)에서 잘리지 않게 위·아래 10% 안쪽에 글자·계정 표시를 둠 */
    private const val SAFE_BOTTOM = H * 0.9f - 40f

    private fun footer(c: Canvas, meta: Meta, color: Int, y: Float, safe: Boolean = false) {
        c.drawText("${meta.sourceName} · ${date(meta.time)}", PAD, y, paint(34f, color, bold = false))
        if (safe) Watermark.corner(c, meta.mark, W, H, bottom = H - y - 8f) else Watermark.corner(c, meta.mark, W, H)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private fun pill(c: Canvas, text: String, x: Float, y: Float, bg: Int, fg: Int, size: Float = 40f): RectF {
        val tp = paint(size, fg)
        val r = RectF(x, y, x + tp.measureText(text) + size * 1.6f, y + size * 1.95f)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill(bg))
        c.drawText(text, r.left + size * 0.8f, r.top + size * 1.32f, tp)
        return r
    }

    fun cover(headline: String, meta: Meta): Bitmap {
        val (ti, ci, _) = design(meta.design)
        val t = THEMES[ti]
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = (W - PAD * 2).toInt()
        when (ci) {
            // 1) 그라데이션 + 큰 원 장식, 제목 가운데
            0 -> {
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), t.deep, t.deep2, Shader.TileMode.CLAMP) })
                c.drawCircle(W - 60f, 90f, 330f, fill(0x14FFFFFF))
                c.drawCircle(W - 40f, 60f, 190f, fill(0x14FFFFFF))
                pill(c, meta.tag, PAD, 150f, t.accent, 0xFFFFFFFF.toInt())
                val l = fit(headline, paint(96f, 0xFFFFFFFF.toInt()), w, 700f, 6, 56f)
                val top = 300f + (760f - l.height) / 2f
                c.drawRect(PAD, top - 44f, PAD + 120f, top - 34f, fill(t.light))
                c.draw(l, PAD, top)
                footer(c, meta, 0xCCFFFFFF.toInt(), SAFE_BOTTOM, safe = true)
            }
            // 2) 위는 진한 색 판 + 큰 날짜, 아래는 밝은 바탕에 제목
            1 -> {
                c.drawColor(t.paper)
                val split = 520f
                c.drawRect(0f, 0f, W.toFloat(), split, Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), split, t.deep, t.deep2, Shader.TileMode.CLAMP) })
                pill(c, meta.tag, PAD, 165f, t.accent, 0xFFFFFFFF.toInt())
                val dp = paint(190f, alpha(t.light, 0xE6))
                c.drawText(SimpleDateFormat("M.d", Locale.KOREA).format(Date(meta.time)), PAD - 8f, split - 70f, dp)
                val l = fit(headline, paint(100f, t.ink), w, H - split - 360f, 5, 52f)
                val top = split + 150f + (H - split - 360f - l.height) / 2f
                c.drawRect(PAD, top - 50f, PAD + 140f, top - 38f, fill(t.accent))
                c.draw(l, PAD, top)
                footer(c, meta, GRAY, SAFE_BOTTOM, safe = true)
            }
            // 3) 밝은 바탕 + 굵은 테두리, 제목 크게
            2 -> {
                c.drawColor(t.paper)
                val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 16f; color = t.accent }
                c.drawRect(44f, 44f, W - 44f, H - 44f, st)
                c.drawRect(44f, 44f, W - 44f, 270f, fill(t.accent))
                c.drawText(meta.tag, PAD + 20f, 230f, paint(54f, 0xFFFFFFFF.toInt()))
                val l = fit(headline, paint(98f, t.ink), w - 40, 720f, 6, 56f)
                val top = 320f + (780f - l.height) / 2f
                c.draw(l, PAD + 20f, top)
                c.drawRect(PAD + 20f, top + l.height + 40f, PAD + 220f, top + l.height + 50f, fill(t.accent))
                c.drawText("${meta.sourceName} · ${date(meta.time)}", PAD + 20f, SAFE_BOTTOM, paint(34f, GRAY, bold = false))
                Watermark.corner(c, meta.mark, W, H, margin = 80f, bottom = H - SAFE_BOTTOM - 8f)
            }
            // 4) 진한 바탕 + 비스듬한 띠, 제목은 아래쪽
            3 -> {
                c.drawColor(t.deep)
                val band = android.graphics.Path().apply { moveTo(0f, 520f); lineTo(W.toFloat(), 200f); lineTo(W.toFloat(), 420f); lineTo(0f, 740f); close() }
                c.drawPath(band, fill(alpha(t.accent, 0xCC)))
                val band2 = android.graphics.Path().apply { moveTo(0f, 780f); lineTo(W.toFloat(), 460f); lineTo(W.toFloat(), 490f); lineTo(0f, 810f); close() }
                c.drawPath(band2, fill(alpha(t.light, 0x99)))
                c.drawText(meta.tag, PAD, 205f, paint(46f, t.light))
                c.drawRect(PAD, 230f, PAD + paint(46f, t.light).measureText(meta.tag), 236f, fill(t.light))
                val l = fit(headline, paint(90f, 0xFFFFFFFF.toInt()), w, 420f, 4, 52f)
                c.draw(l, PAD, SAFE_BOTTOM - 110f - l.height)
                footer(c, meta, 0xCCFFFFFF.toInt(), SAFE_BOTTOM, safe = true)
            }
            // 5) 강조색 통바탕 + 큰 따옴표, 잡지 표지 느낌
            else -> {
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, H.toFloat(), t.accent, t.deep2, Shader.TileMode.CLAMP) })
                pill(c, meta.tag, PAD, 165f, t.deep, t.light)
                val l = fit(headline, paint(100f, 0xFFFFFFFF.toInt()), w, 640f, 6, 56f)
                val top = 400f + (H - 640f - l.height) / 2f
                c.drawText("“", PAD - 16f, top + 150f, paint(420f, 0x40FFFFFF))
                c.draw(l, PAD, top + 40f)
                c.drawRect(PAD, SAFE_BOTTOM - 80f, W - PAD, SAFE_BOTTOM - 76f, fill(0x66FFFFFF))
                footer(c, meta, 0xDDFFFFFF.toInt(), SAFE_BOTTOM, safe = true)
            }
        }
        return bmp
    }

    fun points(headline: String, points: List<String>, meta: Meta, page: Int, pages: Int): Bitmap {
        val (ti, _, pi) = design(meta.design)
        val t = THEMES[ti]
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val label = if (pages > 1) "핵심만 정리 $page/$pages" else "핵심만 정리"
        val bottomGap = if (meta.mark.isEmpty) 170f else 210f
        val first = 1 + (page - 1) * MAX_POINTS_PER_CARD
        when (pi) {
            // 1) 밝은 바탕 + 번호 동그라미
            0 -> {
                c.drawColor(t.paper)
                c.drawRect(0f, 0f, W.toFloat(), 18f, fill(t.accent))
                c.drawText(label, PAD, 150f, paint(38f, t.accent))
                val hl = fit(headline, paint(60f, t.ink), (W - PAD * 2).toInt(), 230f, 3, 44f)
                c.draw(hl, PAD, 190f)
                var y = 190f + hl.height + 50f
                c.drawRect(PAD, y, W - PAD, y + 3f, fill(alpha(t.ink, 0x22)))
                y += 56f
                val textW = (W - PAD * 2 - 96f).toInt()
                val (layouts, size, gap) = shrink(points, H - bottomGap - y, 54f) { l, s -> layout(pointText(l, t.accent), paint(s, t.ink), textW, 1.28f) }
                val num = paint(size * 0.62f, 0xFFFFFFFF.toInt())
                layouts.forEachIndexed { i, l ->
                    val r = size * 0.56f
                    val cy = y + size * 0.62f
                    c.drawCircle(PAD + r, cy, r, fill(t.accent))
                    val n = "${first + i}"
                    c.drawText(n, PAD + r - num.measureText(n) / 2f, cy + num.textSize * 0.36f, num)
                    c.draw(l, PAD + 96f, y)
                    y += l.height + gap
                }
                footer(c, meta, GRAY, H - 100f)
            }
            // 2) 항목마다 둥근 상자: 위에 작은 항목 이름, 아래 큰 내용
            1 -> {
                c.drawColor(t.paper)
                c.drawRect(0f, 0f, 22f, H.toFloat(), fill(t.accent))
                c.drawText(label, PAD, 140f, paint(36f, t.accent))
                val hl = fit(headline, paint(58f, t.ink), (W - PAD * 2).toInt(), 220f, 3, 42f)
                c.draw(hl, PAD, 175f)
                var y = 175f + hl.height + 60f
                val boxW = W - PAD * 2
                val innerW = (boxW - 64f).toInt()
                val parts = points.map { splitPoint(it) }
                var size = 52f
                var blocks: List<Pair<StaticLayout?, StaticLayout>>
                var pad: Float
                while (true) {
                    val s = size
                    blocks = parts.map { (k, v) -> k?.let { layout(it, paint(s * 0.7f, t.accent), innerW, 1.1f) } to layout(v, paint(s, t.ink), innerW, 1.2f) }
                    pad = s * 0.5f
                    val total = blocks.sumOf { (k, v) -> ((k?.height ?: 0) + v.height).toDouble() + pad * 2 + (if (k != null) s * 0.2f else 0f) } + (blocks.size - 1) * 22.0
                    if (total <= H - bottomGap - y || size <= 32f) break
                    size -= 3f
                }
                blocks.forEach { (k, v) ->
                    val h = (k?.height ?: 0) + v.height + pad * 2 + (if (k != null) size * 0.2f else 0f)
                    c.drawRoundRect(RectF(PAD, y, PAD + boxW, y + h), 28f, 28f, fill(0xFFFFFFFF.toInt()))
                    c.drawRoundRect(RectF(PAD, y, PAD + boxW, y + h), 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = alpha(t.accent, 0x55) })
                    var yy = y + pad
                    if (k != null) { c.draw(k, PAD + 32f, yy); yy += k.height + size * 0.2f }
                    c.draw(v, PAD + 32f, yy)
                    y += h + 22f
                }
                footer(c, meta, GRAY, H - 100f)
            }
            // 3) 위는 진한 띠에 제목, 아래는 표 (왼쪽 항목 / 오른쪽 내용)
            2 -> {
                c.drawColor(t.paper)
                val hl = fit(headline, paint(58f, 0xFFFFFFFF.toInt()), (W - PAD * 2).toInt(), 220f, 3, 42f)
                val bandH = 150f + hl.height + 60f
                c.drawRect(0f, 0f, W.toFloat(), bandH, Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), bandH, t.deep, t.deep2, Shader.TileMode.CLAMP) })
                c.drawText(label, PAD, 110f, paint(36f, t.light))
                c.draw(hl, PAD, 150f)
                var y = bandH + 50f
                val parts = points.map { splitPoint(it) }
                val keyW = (W - PAD * 2) * 0.36f
                val valW = (W - PAD * 2 - keyW - 24f).toInt()
                var size = 50f
                var rows: List<Pair<StaticLayout?, StaticLayout>>
                while (true) {
                    val s = size
                    rows = parts.map { (k, v) -> k?.let { layout(it, paint(s * 0.86f, t.accent), keyW.toInt(), 1.15f) } to layout(v, paint(s, t.ink), if (k == null) (W - PAD * 2).toInt() else valW, 1.2f) }
                    val total = rows.sumOf { (k, v) -> maxOf(k?.height ?: 0, v.height).toDouble() + s * 1.1f }
                    if (total <= H - bottomGap - y || size <= 32f) break
                    size -= 3f
                }
                rows.forEachIndexed { i, (k, v) ->
                    val h = maxOf(k?.height ?: 0, v.height).toFloat()
                    if (i % 2 == 0) c.drawRect(PAD - 20f, y - size * 0.4f, W - PAD + 20f, y + h + size * 0.45f, fill(alpha(t.accent, 0x14)))
                    if (k != null) { c.draw(k, PAD, y); c.draw(v, PAD + keyW + 24f, y) } else c.draw(v, PAD, y)
                    y += h + size * 1.1f
                }
                footer(c, meta, GRAY, H - 100f)
            }
            // 4) 진한 바탕 + 큰 숫자(01, 02 …)
            else -> {
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), t.deep, t.deep2, Shader.TileMode.CLAMP) })
                c.drawText(label, PAD, 140f, paint(36f, t.light))
                val hl = fit(headline, paint(60f, 0xFFFFFFFF.toInt()), (W - PAD * 2).toInt(), 230f, 3, 44f)
                c.draw(hl, PAD, 175f)
                var y = 175f + hl.height + 50f
                c.drawRect(PAD, y, PAD + 120f, y + 8f, fill(t.light))
                y += 60f
                val textW = (W - PAD * 2 - 130f).toInt()
                val (layouts, size, gap) = shrink(points, H - bottomGap - y, 52f) { l, s -> layout(pointText(l, t.light), paint(s, 0xFFFFFFFF.toInt()), textW, 1.26f) }
                val np = paint(size * 1.05f, t.light)
                layouts.forEachIndexed { i, l ->
                    c.drawText("%02d".format(first + i), PAD, y + size * 0.95f, np)
                    c.draw(l, PAD + 130f, y)
                    y += l.height + gap
                    if (i < layouts.size - 1) c.drawRect(PAD + 130f, y - gap / 2f, W - PAD, y - gap / 2f + 2f, fill(0x26FFFFFF))
                }
                footer(c, meta, 0xCCFFFFFF.toInt(), H - 100f)
            }
        }
        return bmp
    }

    /** 남은 높이(avail)에 다 들어갈 때까지 글자 크기를 함께 줄임 → (줄들, 글자 크기, 줄 사이) */
    private fun shrink(points: List<String>, avail: Float, start: Float, make: (String, Float) -> StaticLayout): Triple<List<StaticLayout>, Float, Float> {
        var size = start
        while (true) {
            val s = size
            val layouts = points.map { make(it, s) }
            val gap = s * 0.85f
            val total = layouts.sumOf { it.height } + gap * (layouts.size - 1)
            if (total <= avail || size <= 34f) return Triple(layouts, s, gap)
            size -= 3f
        }
    }

    /**
     * 뉴스 기사용 첫 이미지: 페이지 캡처에서 제목 ~ 날짜 ~ 요약(부제) 부분만 잘라, 위에 매체명을 붙임.
     * 첫 사진이 나오기 전까지만 자르고, 사진이 멀리 있으면 가로의 1.35배에서 가장 가까운 여백에서 자름.
     * 제목 위치를 못 찾았거나 잘라낸 부분이 너무 짧으면 null (→ 직접 그린 표지 카드 사용)
     */
    fun articleHeader(src: Bitmap, title: android.graphics.Rect?, images: List<android.graphics.Rect>, meta: Meta): Bitmap? {
        if (title == null || title.height() <= 0 || title.top >= src.height) return null
        val w = src.width
        val row = IntArray(w)
        fun blank(y: Int): Boolean { src.getPixels(row, 0, w, 0, y, w, 1); return ThreadsKit.isBlankRow(row) }
        val top = (title.top - w * 3 / 100).coerceAtLeast(0)
        val limit = minOf(src.height, top + w * 135 / 100)
        val firstImage = images.filter { it.top >= title.bottom - 4 && it.height() > w / 5 }.minOfOrNull { it.top }
        var bottom = limit
        if (firstImage != null && firstImage <= limit) bottom = firstImage
        else while (bottom > title.bottom + w / 5 && !blank(bottom - 1)) bottom-- // 글 중간이면 위쪽 가장 가까운 여백까지
        while (bottom > title.bottom && blank(bottom - 1)) bottom-- // 아래 빈 공간 제거
        bottom = minOf(src.height, bottom + w * 4 / 100)
        if (bottom - top < w / 4) return null

        val scale = W.toFloat() / w
        val bodyH = ((bottom - top) * scale).toInt()
        val headH = 150
        val out = Bitmap.createBitmap(W, headH + bodyH + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFFFFFFFF.toInt())
        c.drawRect(0f, 0f, W.toFloat(), 18f, Paint().apply { color = BLUE })
        val side = (title.left * scale).coerceIn(36f, PAD) // 기사 글과 왼쪽 줄 맞춤
        c.drawText(meta.sourceName, side, 104f, paint(46f, BLUE))
        val dp = paint(32f, GRAY, bold = false)
        c.drawText(meta.tag, W - side - dp.measureText(meta.tag), 100f, dp)
        c.drawRect(side, headH - 4f, W - side, headH - 1f, Paint().apply { color = 0xFFDDE3EE.toInt() })
        c.drawBitmap(src, android.graphics.Rect(0, top, w, bottom), android.graphics.Rect(0, headH, W, headH + bodyH), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** 핵심 정리 카드들만 (첫 이미지를 기사 캡처로 쓸 때) */
    fun pointCards(title: String, points: List<String>, meta: Meta): List<Bitmap> {
        val chunks = points.filter { it.isNotBlank() }.chunked(MAX_POINTS_PER_CARD)
        return chunks.mapIndexed { i, ps -> points(title, ps, meta, i + 1, chunks.size) }
    }

    /** 표지 + 핵심 정리 카드들 */
    fun render(title: String, summary: Summary?, meta: Meta): List<Bitmap> {
        val headline = summary?.headline?.takeIf { it.isNotBlank() } ?: title
        val out = mutableListOf(cover(headline, meta))
        val chunks = summary?.points.orEmpty().filter { it.isNotBlank() }.chunked(MAX_POINTS_PER_CARD)
        chunks.forEachIndexed { i, ps -> out += points(title, ps, meta, i + 1, chunks.size) }
        return out
    }
}
