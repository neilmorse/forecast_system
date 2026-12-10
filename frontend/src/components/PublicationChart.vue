<script setup lang="ts">
import { ref, watchEffect } from 'vue'
import Chart from '../workspace/assets/chart.js'

const props = defineProps<{ points: [string, number][]; label: string; compact?: boolean; bars?: boolean; series?: {name:string; color:string; values:number[]}[] }>()
const canvas = ref<HTMLCanvasElement>()
watchEffect((cleanup) => {
  if (!canvas.value || !props.points.length) return
  const compact = !!props.compact
  const graph = new Chart(canvas.value, {
    type: props.bars ? 'bar' : 'line',
    data: {
      labels: props.points.map(([period]) => period),
      datasets: props.series?.map((s,i)=>({label:s.name,data:s.values,borderColor:s.color,backgroundColor:!props.bars && i===0?'#22699a12':s.color,borderWidth:props.bars?0:2,maxBarThickness:props.bars?22:undefined,pointRadius:props.points.length===1?3:0,fill:i===0})) ?? [{
        label: props.label, data: props.points.map(([, count]) => count),
        borderColor: '#18699e', maxBarThickness: compact ? undefined : 48, borderRadius: props.bars ? 3 : 0, backgroundColor: props.bars ? (compact ? '#9d9fe4' : '#377dad') : '#22699a12',
        borderWidth: props.bars ? 0 : 2, pointRadius: props.points.length === 1 ? 4 : compact ? 0 : 2,
        pointBackgroundColor: '#18699e', fill: !compact && !props.bars,
      }],
    },
    options: {
      responsive: true, maintainAspectRatio: false, animation: false,
      plugins: { legend: { display: false }, tooltip: { enabled: !compact } },
      scales: {
        x: { display: !compact, offset: !!(props.bars && props.series) || props.points.length === 1, grid: { display: false }, ticks: { maxTicksLimit: 8 } },
        y: { display: !compact, beginAtZero: true, grid: { color: '#e6edf4' }, ticks: { precision: 0, maxTicksLimit: 5 } },
      },
    },
  })
  cleanup(() => graph.destroy())
}, { flush: 'post' })
</script>
<template><canvas ref="canvas" role="img" :aria-label="label" /></template>
