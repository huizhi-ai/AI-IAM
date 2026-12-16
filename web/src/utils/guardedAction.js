import { ElMessageBox } from 'element-plus'
import { lang } from '../i18n'

/**
 * 先确认、再执行一个可能被后端业务规则拒绝的写操作（删除角色 / 权限码、启用部门等）。
 * 后端拒绝时 message 已是完整中文原因（如「仍分配给 3 个用户（…）」），
 * 用弹窗原样展示，避免几秒就消失的气泡提示让人看不完。
 *
 * @returns {Promise<boolean>} 真正执行成功返回 true；取消或被拒绝返回 false
 */
export async function confirmThenRun({ title, message, confirmText = '确定', type = 'warning', run, failTitle = '操作未完成' }) {
  try {
    await ElMessageBox.confirm(message, title, {
      type,
      confirmButtonText: confirmText,
      cancelButtonText: lang.value === 'en' ? 'Cancel' : '取消'
    })
  }
  catch {
    return false
  }
  try {
    await run()
    return true
  }
  catch (e) {
    await ElMessageBox.alert(e.message, failTitle, {
      type: 'warning',
      confirmButtonText: lang.value === 'en' ? 'OK' : '知道了'
    }).catch(() => {})
    return false
  }
}
