<script setup>
defineProps({ room: { type: Object, required: true }, source: { type: String, default: 'screen' }, watermark: String, watermarkColor: { type: String, default: '#475e73' }, offline: Boolean, locked: Boolean, angle: { type: String, default: 'front' } })
</script>

<template>
  <div class="patrol-scene" :class="{ 'is-offline': offline }">
    <svg class="patrol-art" viewBox="0 0 640 360" xmlns="http://www.w3.org/2000/svg" role="img" :aria-label="`${room.name} ${source === 'screen' ? '教学屏幕' : '教室摄像头'}示意画面`">
      <template v-if="!offline && !locked">
        <template v-if="source === 'screen'">
          <rect width="640" height="360" :fill="['#e8f1ec', '#ecf0f9', '#f8f1e7'][room.theme || 0]" />
          <rect x="28" y="28" width="584" height="304" rx="5" fill="#ffffff" opacity=".65" />
          <text x="52" y="64" fill="#647a74" font-size="12" font-family="sans-serif">CLASSAEGIS / {{ room.lesson }}课堂</text>
          <text x="52" y="124" fill="#293f49" font-size="30" font-weight="600" font-family="sans-serif">{{ ['让思考，在课堂发生', '发现生活中的数学', '一起探索新的世界'][room.theme || 0] }}</text>
          <text x="53" y="157" fill="#819197" font-size="12" font-family="sans-serif">观察 · 提问 · 合作 · 表达</text>
          <line x1="54" y1="185" x2="275" y2="185" stroke="#a3bcb3" />
          <text x="53" y="222" fill="#62767c" font-size="13" font-family="sans-serif">01　想一想，你有哪些发现？</text>
          <text x="53" y="253" fill="#62767c" font-size="13" font-family="sans-serif">02　和你的学习伙伴分享。</text>
          <circle cx="495" cy="222" r="69" fill="#cedfd8" />
          <path d="M444 246L477 179L511 246Z" fill="#6a9585" /><path d="M485 263L521 192L557 263Z" fill="#a8bdb2" />
          <circle cx="545" cy="155" r="14" fill="#e7be7a" />
          <text x="52" y="310" fill="#91a29f" font-size="10" font-family="sans-serif">学习，从好奇开始</text>
          <text x="555" y="310" fill="#91a29f" font-size="10" font-family="sans-serif">01 / 12</text>
        </template>
        <template v-else>
          <rect width="640" height="360" fill="#e5eaed" />
          <path d="M0 0H640L560 210H80Z" fill="#f1f3f4" /><path d="M0 360H640L560 210H80Z" fill="#d4dadd" />
          <path d="M0 0L80 90V210L0 360Z" fill="#dde5e9" /><path d="M640 0L560 90V210L640 360Z" fill="#d9e2e7" />
          <rect x="80" y="85" width="480" height="125" fill="#e8e6dd" />
          <rect x="190" y="105" width="260" height="89" rx="2" fill="#476f69" />
          <text x="320" y="148" text-anchor="middle" fill="#eef5ec" font-size="18" font-family="sans-serif">{{ angle === 'back' ? '自主学习 · 合作探究' : room.lesson + ' · 学习与分享' }}</text>
          <text x="320" y="174" text-anchor="middle" fill="#b7d1c7" font-size="10" font-family="sans-serif">{{ room.name }} / {{ room.teacher }}</text>
          <g fill="#afc6d4" stroke="#f5f7f8" stroke-width="3"><path d="M18 63L65 100V169L18 181Z" /><path d="M575 100L620 63V181L575 169Z" /></g>
          <g v-for="row in 3" :key="row">
            <g v-for="col in 5" :key="col" :transform="`translate(${82 + col * 78 - row * 10}, ${183 + row * 42})`">
              <circle cx="4" cy="-3" :r="7 + row" fill="#84959d" />
              <path d="M-10 20Q-10 2 4 2Q18 2 18 20" fill="#aebfc9" />
              <path d="M-20 18H30L39 32H-29Z" fill="#baad98" /><path d="M-24 32V43M34 32V43" stroke="#9ba7ae" stroke-width="3" />
            </g>
          </g>
          <rect x="280" y="20" width="80" height="5" rx="2" fill="#d5dce1" />
          <text x="18" y="25" fill="#74848d" font-size="10" font-family="sans-serif">{{ angle === 'back' ? '后置摄像头' : '前置摄像头' }} / 教室示意</text>
        </template>
        <g v-if="watermark" :fill="watermarkColor" opacity=".5" font-size="12" font-family="sans-serif">
          <text x="80" y="105" transform="rotate(-16 80 105)">{{ watermark }}</text>
          <text x="120" y="285" transform="rotate(-16 120 285)">{{ watermark }}</text>
        </g>
      </template>
      <template v-else>
        <rect width="640" height="360" fill="#edf0f5" />
        <rect x="295" y="124" width="50" height="34" rx="3" fill="none" stroke="#a8b2c1" stroke-width="2" />
        <path d="M320 158V172M308 172H332" stroke="#a8b2c1" stroke-width="2" />
        <text x="320" y="208" text-anchor="middle" fill="#7e8b9e" font-size="16" font-family="sans-serif">{{ locked ? '已模拟锁屏' : '设备离线' }}</text>
        <text x="320" y="237" text-anchor="middle" fill="#a0aaba" font-size="11" font-family="sans-serif">{{ locked ? '再次点击锁屏按钮可恢复演示' : '上线后可继续巡视' }}</text>
      </template>
    </svg>
    <span class="patrol-scene-badge">示意画面</span>
  </div>
</template>
