package com.jwchoi.rotakey.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.slice.Slice
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.jwchoi.rotakey.R
import java.util.UUID

/**
 * Rotakey 자동완성 서비스.
 * - 결정 D4: 잠긴 상태에서는 어떤 사이트의 계정이 있는지도 드러내지 않는다.
 *   추천은 항상 "Rotakey로 입력" 1개 → 누르면 생체인증 → 그때 일치 항목을 찾아 바로 채운다.
 * - 네트워크를 쓰지 않는다. 다른 앱 화면 구조는 자동완성 프레임워크가 넘겨준 것만 읽는다.
 */
class RotakeyAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val parsed = StructureParser.parse(structure)
        // 우리 앱 자신의 입력칸에는 추천하지 않는다.
        if (parsed.packageName == packageName) return callback.onSuccess(null)
        val form = parsed.form ?: return callback.onSuccess(null)
        val ids = form.allIds
        if (ids.isEmpty()) return callback.onSuccess(null)

        val authIntent = Intent(this, AutofillAuthActivity::class.java)
        val flags = PendingIntent.FLAG_CANCEL_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) // 시스템이 화면 구조를 덧붙인다
        val sender = PendingIntent.getActivity(this, UUID.randomUUID().hashCode(), authIntent, flags).intentSender

        val label = when (form.kind) {
            FormKind.LOGIN -> "Rotakey로 입력"
            FormKind.CHANGE -> "Rotakey: 비밀번호 변경 입력"
            FormKind.NEW_ONLY -> "Rotakey: 새 비밀번호 만들어 입력"
        }
        val presentation = presentation(this, label)
        val inline = if (Build.VERSION.SDK_INT >= 30) inlineFor(request, label) else null

        val dataset = Dataset.Builder(presentation).apply {
            for (id in ids) {
                if (Build.VERSION.SDK_INT >= 30 && inline != null) setValueCompat30(this, id, presentation, inline)
                else @Suppress("DEPRECATION") setValue(id, null, presentation)
            }
            if (Build.VERSION.SDK_INT >= 30 && inline != null) setInlineCompat30(this, inline)
            setAuthentication(sender)
        }.build()

        val response = FillResponse.Builder().addDataset(dataset)
        // 저장/갱신 제안을 받기 위한 정보: 비밀번호 칸은 필수, 아이디 칸은 선택
        val pwIds = form.passwordIds.toTypedArray()
        if (pwIds.isNotEmpty()) {
            val save = SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_PASSWORD or SaveInfo.SAVE_DATA_TYPE_USERNAME, pwIds)
            form.username?.let { save.setOptionalIds(arrayOf(it.id)) }
            // 웹/앱이 화면 전환 없이 로그인하는 경우에도 저장 제안이 나오도록
            save.setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
            response.setSaveInfo(save.build())
        }
        callback.onSuccess(response.build())
    }

    @SuppressLint("NewApi")
    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess()
        val parsed = StructureParser.parse(structure, readValues = true)
        val form = parsed.form ?: return callback.onSuccess()
        val newPw = form.newPasswords.mapNotNull { it.value }.firstOrNull { it.isNotEmpty() }
        val currentPw = form.currentPassword.mapNotNull { it.value }.firstOrNull { it.isNotEmpty() }
        val password = newPw ?: currentPw ?: return callback.onSuccess()
        val username = form.username?.value.orEmpty()

        // 보안: 비밀번호를 인텐트(시스템 프로세스에 남을 수 있음)에 싣지 않고, 이 프로세스 메모리에만 잠깐 둔다.
        val token = SaveRequestHolder.put(
            SaveRequestHolder.Item(parsed.packageName, parsed.webDomain, username, password, appLabel(parsed.packageName)),
        )
        val intent = Intent(this, AutofillSaveActivity::class.java).putExtra(AutofillSaveActivity.EXTRA_TOKEN, token)
        if (Build.VERSION.SDK_INT >= 28) {
            val pi = PendingIntent.getActivity(this, token.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
            callback.onSuccess(pi.intentSender)
        } else {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            callback.onSuccess()
        }
    }

    private fun appLabel(pkg: String): String? = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    @RequiresApi(30)
    private fun inlineFor(request: FillRequest, label: String): InlinePresentation? {
        val spec: InlinePresentationSpec = request.inlineSuggestionsRequest?.inlinePresentationSpecs?.firstOrNull() ?: return null
        return inlinePresentation(this, spec, label)
    }

    companion object {
        fun presentation(context: Context, text: String): RemoteViews =
            RemoteViews(context.packageName, R.layout.autofill_item).apply { setTextViewText(R.id.text, text) }

        @RequiresApi(30)
        fun inlinePresentation(context: Context, spec: InlinePresentationSpec, title: String): InlinePresentation? {
            if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null
            // 추천을 길게 누를 때 쓰이는 출처 표시용 PendingIntent(Rotakey 앱 열기)
            val attribution = PendingIntent.getActivity(
                context, 0, Intent(context, com.jwchoi.rotakey.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            val slice: Slice = InlineSuggestionUi.newContentBuilder(attribution)
                .setTitle(title)
                .setStartIcon(Icon.createWithResource(context, R.drawable.ic_autofill_key))
                .setContentDescription(title)
                .build().slice
            return InlinePresentation(slice, spec, false)
        }

        @RequiresApi(30)
        private fun setValueCompat30(b: Dataset.Builder, id: AutofillId, p: RemoteViews, inline: InlinePresentation) {
            @Suppress("DEPRECATION") b.setValue(id, null, p, inline)
        }

        @RequiresApi(30)
        private fun setInlineCompat30(b: Dataset.Builder, inline: InlinePresentation) {
            @Suppress("DEPRECATION") b.setInlinePresentation(inline)
        }
    }
}

/** 저장 요청 값을 같은 프로세스 메모리에만 잠깐 보관(5분 후 폐기, 1회 사용) */
object SaveRequestHolder {
    data class Item(
        val packageName: String,
        val webDomain: String?,
        val username: String,
        val password: String,
        val appLabel: String?,
        val createdAt: Long = System.currentTimeMillis(),
    )

    private val items = mutableMapOf<String, Item>()

    @Synchronized
    fun put(item: Item): String {
        val now = System.currentTimeMillis()
        items.entries.removeAll { now - it.value.createdAt > 5 * 60 * 1000 }
        val token = UUID.randomUUID().toString()
        items[token] = item
        return token
    }

    @Synchronized
    fun take(token: String?): Item? = token?.let { items.remove(it) }
}
