/** Cambodia's provinces (value = English name, stored on the address). Phnom Penh is CITY delivery. */
export const PHNOM_PENH = 'Phnom Penh'

export const PROVINCES: { name: string; nameKh: string }[] = [
  { name: 'Banteay Meanchey', nameKh: 'បន្ទាយមានជ័យ' },
  { name: 'Battambang', nameKh: 'បាត់ដំបង' },
  { name: 'Kampong Cham', nameKh: 'កំពង់ចាម' },
  { name: 'Kampong Chhnang', nameKh: 'កំពង់ឆ្នាំង' },
  { name: 'Kampong Speu', nameKh: 'កំពង់ស្ពឺ' },
  { name: 'Kampong Thom', nameKh: 'កំពង់ធំ' },
  { name: 'Kampot', nameKh: 'កំពត' },
  { name: 'Kandal', nameKh: 'កណ្ដាល' },
  { name: 'Kep', nameKh: 'កែប' },
  { name: 'Koh Kong', nameKh: 'កោះកុង' },
  { name: 'Kratie', nameKh: 'ក្រចេះ' },
  { name: 'Mondulkiri', nameKh: 'មណ្ឌលគិរី' },
  { name: 'Oddar Meanchey', nameKh: 'ឧត្ដរមានជ័យ' },
  { name: 'Pailin', nameKh: 'ប៉ៃលិន' },
  { name: 'Preah Sihanouk', nameKh: 'ព្រះសីហនុ' },
  { name: 'Preah Vihear', nameKh: 'ព្រះវិហារ' },
  { name: 'Prey Veng', nameKh: 'ព្រៃវែង' },
  { name: 'Pursat', nameKh: 'ពោធិ៍សាត់' },
  { name: 'Ratanakiri', nameKh: 'រតនគិរី' },
  { name: 'Siem Reap', nameKh: 'សៀមរាប' },
  { name: 'Stung Treng', nameKh: 'ស្ទឹងត្រែង' },
  { name: 'Svay Rieng', nameKh: 'ស្វាយរៀង' },
  { name: 'Takeo', nameKh: 'តាកែវ' },
  { name: 'Tbong Khmum', nameKh: 'ត្បូងឃ្មុំ' },
]

/** The province in the UI language (Phnom Penh included). */
export function provinceLabel(province: string, language: string): string {
  if (language !== 'km') return province
  if (province === PHNOM_PENH) return 'ភ្នំពេញ'
  return PROVINCES.find((p) => p.name === province)?.nameKh ?? province
}
