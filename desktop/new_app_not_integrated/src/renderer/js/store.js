// Jednoduché ukládání nastavení UI (localStorage, odolné vůči chybám)
const Store = {
  get(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      if (raw === null) return fallback;
      const value = JSON.parse(raw);
      return value === null ? fallback : value;
    } catch {
      return fallback;
    }
  },
  // Objekt s nastavením; poškozená nebo jiná hodnota se nahradí prázdným objektem
  getObject(key) {
    const value = this.get(key, {});
    return value && typeof value === 'object' && !Array.isArray(value) ? value : {};
  },
  set(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch {
      /* nevadí – nastavení se jen neuloží */
    }
  },
  remove(key) {
    try {
      localStorage.removeItem(key);
    } catch {
      /* nic */
    }
  },
};
