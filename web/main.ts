import { createApp } from "vue";
import { createPinia } from "pinia";
import App from "./App.vue";
import { say } from "./store";
import "./style.css";
const app = createApp(App);
app.use(createPinia());
app.config.errorHandler = (e) => say((e as Error).message || "请重试");
app.mount("#app");
