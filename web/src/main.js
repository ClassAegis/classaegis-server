import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import './style.css'
import './console-design.css'
import './campus.css'
import './patrol.css'
import './timetable.css'
import './operations.css'
import './teaching.css'
import './information.css'
import './terminal.css'
import './extensions.css'
import './visual-polish.css'
import './smart.css'
import App from './App.vue'

const teacherPortal = new URLSearchParams(location.search).get('portal') === 'teacher'
const mount = root => createApp(root).use(ElementPlus).mount('#app')
if (teacherPortal) import('./components/smart/TeacherRepairPortal.vue').then(module => mount(module.default))
else mount(App)
