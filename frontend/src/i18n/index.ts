import i18n from 'i18next'
import { initReactI18next } from 'react-i18next'
import en from './en.json'
import km from './km.json'

const STORAGE_KEY = 'psar.language'

let savedLanguage = 'en'
try {
  savedLanguage = localStorage.getItem(STORAGE_KEY) ?? 'en'
} catch {
  /* storage unavailable */
}

void i18n.use(initReactI18next).init({
  resources: { en: { translation: en }, km: { translation: km } },
  lng: savedLanguage,
  fallbackLng: 'en',
  interpolation: { escapeValue: false },
})

document.documentElement.lang = i18n.language
i18n.on('languageChanged', (language) => {
  document.documentElement.lang = language
})

/** Switch the UI language and remember it ('en' | 'km'). */
export function setLanguage(language: 'en' | 'km'): void {
  void i18n.changeLanguage(language)
  try {
    localStorage.setItem(STORAGE_KEY, language)
  } catch {
    /* storage unavailable */
  }
}

export default i18n
