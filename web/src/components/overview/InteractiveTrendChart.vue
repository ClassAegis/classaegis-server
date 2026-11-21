<script setup>
import { computed, ref } from 'vue'

const props = defineProps({
  title: { type: String, required: true },
  labels: { type: Array, required: true },
  series: { type: Array, required: true },
  mode: { type: String, default: 'line' },
  maxValue: { type: Number, default: 120 },
  unit: { type: String, default: '台' },
  bands: { type: Array, default: () => [] },
  labelStride: { type: Number, default: 1 },
})
const hidden = ref([])
const activeIndex = ref(null)
const visibleSeries = computed(() => props.series.filter(series => !hidden.value.includes(series.key)))
const activeLabel = computed(() => activeIndex.value === null ? '' : props.labels[activeIndex.value])
const step = computed(() => 600 / Math.max(1, props.labels.length - 1))
const x = index => 55 + index * step.value
const y = value => 210 - value / props.maxValue * 170
const line = series => series.values.map((value, index) => `${index ? 'L' : 'M'}${x(index)} ${y(value)}`).join(' ')
const totalBefore = (index, seriesIndex) => visibleSeries.value.slice(0, seriesIndex).reduce((sum, series) => sum + series.values[index], 0)
function toggle(key) {
  hidden.value = hidden.value.includes(key) ? hidden.value.filter(item => item !== key) : [...hidden.value, key]
}
function describe(index) {
  return `${props.labels[index]}，${visibleSeries.value.map(series => `${series.name} ${series.values[index]} ${props.unit}`).join('，') || '未选择数据系列'}`
}
</script>

<template>
  <div class="interactive-trend">
    <div class="trend-plot" @mouseleave="activeIndex = null">
      <svg class="trend-chart" viewBox="0 0 700 255" role="group" :aria-label="title">
        <g class="chart-bands" aria-hidden="true">
          <rect v-for="(band, index) in bands" :key="index" :x="55 + band.start * 600" y="40" :width="(band.end - band.start) * 600" height="170" />
        </g>
        <g class="chart-grid" aria-hidden="true">
          <template v-for="index in 5" :key="index">
            <line x1="55" :y1="40 + (index - 1) * 42.5" x2="655" :y2="40 + (index - 1) * 42.5" />
            <text x="8" :y="44 + (index - 1) * 42.5">{{ maxValue * (5 - index) / 4 }}</text>
          </template>
        </g>
        <template v-for="(series, seriesIndex) in visibleSeries" :key="series.key">
          <path v-if="mode === 'line'" :d="line(series)" fill="none" :stroke="series.color" stroke-width="2.5" stroke-linejoin="round" />
          <g v-else :fill="series.color">
            <rect v-for="(value, index) in series.values" :key="index" :x="x(index) - 14" :y="y(value + totalBefore(index, seriesIndex))" width="28" :height="value / maxValue * 170" rx="1" />
          </g>
        </template>
        <line v-if="activeIndex !== null" :x1="x(activeIndex)" :x2="x(activeIndex)" y1="35" y2="210" stroke="#a7b7cc" stroke-dasharray="4 4" />
        <g v-if="activeIndex !== null && mode === 'line'" aria-hidden="true">
          <circle v-for="series in visibleSeries" :key="series.key" :cx="x(activeIndex)" :cy="y(series.values[activeIndex])" r="4" :fill="series.color" stroke="white" stroke-width="2" />
        </g>
        <g class="chart-x-labels" aria-hidden="true"><template v-for="(label, index) in labels" :key="label"><text v-if="index % labelStride === 0 || index === labels.length - 1" :x="x(index)" y="238">{{ label }}</text></template></g>
        <rect v-for="(label, index) in labels" :key="`hit-${label}`" class="chart-hit" :x="Math.max(38, x(index) - step / 2)" y="30" :width="Math.min(step, index === 0 || index === labels.length - 1 ? step / 2 + 17 : step)" height="185" fill="transparent" role="button" tabindex="0" :aria-label="describe(index)" @mouseenter="activeIndex = index" @focus="activeIndex = index" @blur="activeIndex = null" @click="activeIndex = index" @keydown.enter.prevent="activeIndex = index" @keydown.space.prevent="activeIndex = index" @keydown.esc="activeIndex = null"><title>{{ describe(index) }}</title></rect>
      </svg>
      <div v-if="activeIndex !== null" class="trend-tooltip" :style="{ left: `${Math.min(66, Math.max(4, x(activeIndex) / 7 - 10))}%` }" role="status">
        <strong>{{ activeLabel }}</strong><div v-for="series in visibleSeries" :key="series.key"><i :style="{ background: series.color }"></i><span>{{ series.name }}</span><b>{{ series.values[activeIndex] }} {{ unit }}</b></div><span v-if="!visibleSeries.length">点击图例显示数据</span>
      </div>
    </div>
    <div class="chart-legend" role="group" :aria-label="`${title}图例`">
      <button v-for="series in props.series" :key="series.key" :aria-pressed="!hidden.includes(series.key)" :class="{ 'legend-hidden': hidden.includes(series.key) }" @click="toggle(series.key)"><i :style="{ background: series.color }"></i>{{ series.name }}</button>
      <slot name="note" />
    </div>
  </div>
</template>
