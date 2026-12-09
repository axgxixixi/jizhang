package com.jianji.app.ui.ledger

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jianji.app.JianjiApplication
import com.jianji.app.data.PendingItem
import com.jianji.app.data.ledger.BillCategory
import com.jianji.app.data.ledger.LedgerSource
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 手动记账的保存结果。 */
sealed interface ManualSaveResult {
    data object Success : ManualSaveResult
    data object InvalidAmount : ManualSaveResult
    data class Failed(val message: String) : ManualSaveResult
}

/** 记一笔面板的表单内容（金额已是「分」——键盘状态机在面板层完成解析与校验）。 */
data class ManualBillInput(
    val amountCents: Long,
    val isIncome: Boolean,
    val category: BillCategory,
    val source: LedgerSource,
)

/**
 * 记一笔面板的 ViewModel。
 *
 * 挂在根节点（[com.jianji.app.ui.JianjiRoot]）：首页与账单页的 FAB 共用同一个
 * 面板与保存态，不随 Tab 切换重建。
 *
 * 入队后踢一次上传器：登录状态下这笔账随后自动上传，未登录则留在队列里
 * 等登录后自动认领上传（记账永远不依赖网络与登录）。
 */
class AddBillViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JianjiApplication
    private val repository = app.ledgerRepository

    private val _saving = MutableStateFlow(false)

    /** 是否正在保存，用于防止重复提交。 */
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /**
     * 保存手动录入的一笔。
     *
     * 金额非法不会入队；保存过程中 [saving] 为 true，重复调用会被忽略，
     * 因此旋转屏幕或界面重组都不会造成重复提交。
     */
    fun saveManualBill(input: ManualBillInput, onResult: (ManualSaveResult) -> Unit) {
        if (_saving.value) return
        if (input.amountCents <= 0L) {
            onResult(ManualSaveResult.InvalidAmount)
            return
        }
        _saving.value = true
        viewModelScope.launch {
            val result = try {
                val now = System.currentTimeMillis()
                repository.enqueue(
                    PendingItem(
                        clientKey = "manual:${UUID.randomUUID()}",
                        userId = repository.currentOwnerId(),
                        amountCents = input.amountCents,
                        direction = if (input.isIncome) "income" else "expense",
                        // 设计稿：面板不输名称，记录名称直接用分类名
                        title = input.category.label,
                        source = input.source.wire,
                        occurredAt = now,
                        origin = "manual",
                        createdAt = now,
                        category = input.category,
                    )
                )
                app.pendingUploader.kick()
                ManualSaveResult.Success
            } catch (error: Exception) {
                // 数据库异常时明确反馈失败，不给出「已保存」的假象
                ManualSaveResult.Failed(error.javaClass.simpleName)
            }
            _saving.value = false
            onResult(result)
        }
    }
}