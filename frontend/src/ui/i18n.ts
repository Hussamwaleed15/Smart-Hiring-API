export type Lang = 'en' | 'ar';

const dict = {
  en: {
    brand: 'Smart Hiring',
    tagline: 'Recruitment intelligence',
    navJobs: 'Jobs',
    navApply: 'Apply / Submit CV',
    navMonitoring: 'System monitoring',
    themeLight: 'Light',
    themeDark: 'Dark',
    language: 'العربية',
    notifications: 'Notifications',
    noNotifications: 'No notifications yet.',
    clear: 'Clear',
    skip: 'Skip to main content',
    apiKey: 'Recruiter API key',
    apiKeySet: 'API key set',
    apiKeyValue: 'Recruiter API key value',
    apiKeyHint: 'Only needed when AUTH=1',
    save: 'Save',
    cancel: 'Cancel',
  },
  ar: {
    brand: 'التوظيف الذكي',
    tagline: 'منصة ذكاء التوظيف',
    navJobs: 'الوظائف',
    navApply: 'التقديم / إرسال السيرة الذاتية',
    navMonitoring: 'مراقبة النظام',
    themeLight: 'فاتح',
    themeDark: 'داكن',
    language: 'English',
    notifications: 'الإشعارات',
    noNotifications: 'لا توجد إشعارات بعد.',
    clear: 'مسح',
    skip: 'تخطَّ إلى المحتوى الرئيسي',
    apiKey: 'مفتاح API للمسؤول',
    apiKeySet: 'تم ضبط مفتاح API',
    apiKeyValue: 'قيمة مفتاح API للمسؤول',
    apiKeyHint: 'مطلوب فقط عند تفعيل AUTH=1',
    save: 'حفظ',
    cancel: 'إلغاء',
  },
} as const;

export type MessageKey = keyof (typeof dict)['en'];

export function translate(lang: Lang, key: MessageKey): string {
  return dict[lang][key] ?? dict.en[key];
}
