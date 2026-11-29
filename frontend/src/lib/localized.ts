/** The Khmer name when the UI is in Khmer and one exists, otherwise the English name. */
export function localizedName(item: { name: string; nameKh?: string | null }, language: string): string {
  return language === 'km' && item.nameKh ? item.nameKh : item.name
}
