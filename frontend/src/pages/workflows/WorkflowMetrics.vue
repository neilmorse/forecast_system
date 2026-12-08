<script setup lang="ts">
defineProps<{items:{label:string;value:number|null;note?:string;unit?:string;icon?:string}[]}>()
</script>
<template><dl class="grid kpis" :style="{'--n':items.length}"><div v-for="(item,i) in items" :key="item.label" class="kpi">
  <dt class="spread"><span class="kpi-label">{{ item.label }}</span><span :class="['iconbox',['','purple','green','amber'][i%4]]"><i class="ico" :data-i="item.icon??'files'" /></span></dt>
  <dd class="kpi-value"><strong>{{item.value??'—'}}</strong><small v-if="item.unit">{{item.unit}}</small></dd><dd v-if="item.note" class="kpi-note">{{item.note}}</dd>
</div></dl></template>
<style scoped src="../../workspace/workspace.css"></style><style scoped src="../../workspace/assets/icons.css"></style><style scoped>.kpis,.kpi-value{margin:0}.kpi-note{margin:5px 0 0}</style>
