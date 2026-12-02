import { onMounted, onUnmounted, nextTick, ref } from 'vue'

/**
 * 列表页表格限高（与 cslk HIS 的 lib/useTableMaxHeight.js 同口径）。
 *
 * 表格只设最大高度：行少时随内容收缩，超过上限时表格内部滚动；
 * 分页在流内紧跟表格底部，不钉在卡片底。
 *
 * 最大值 = 视口高 - 表格容器顶偏移 - 页面底部留白 - 分页行实高 - 表格卡边框
 *
 * 用法：表格外套一层 ref="tableHoldRef" 的 div，分页 div 绑 ref="footerRef"，
 * el-table 绑 :max-height="tableMaxHeight"。
 */
export function useTableMaxHeight() {
  const tableHoldRef = ref(null)
  const footerRef = ref(null)
  const tableMaxHeight = ref(320)

  const calc = () => {
    const hold = tableHoldRef.value
    if (!hold) return
    const top = hold.getBoundingClientRect().top
    const bottomPad = 12
    const footerH = footerRef.value?.offsetHeight || 0
    tableMaxHeight.value = Math.max(160, Math.floor(window.innerHeight - top - bottomPad - footerH - 2))
  }

  onMounted(async () => {
    await nextTick()
    calc()
    // 字体/图表等异步布局稳定后再校一次
    setTimeout(calc, 120)
    window.addEventListener('resize', calc)
  })

  onUnmounted(() => {
    window.removeEventListener('resize', calc)
  })

  return { tableHoldRef, footerRef, tableMaxHeight }
}
