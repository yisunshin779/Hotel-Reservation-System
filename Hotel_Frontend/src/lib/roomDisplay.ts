import type { SearchCriteria } from '../api/backend'
import { today } from '../lib'
export const photo = (name: string) => 'https://images.unsplash.com/' + (name.toLowerCase().includes('suite') ? 'photo-1616486338812-3dadae4b4ace' : name.toLowerCase().includes('deluxe') ? 'photo-1616594039964-ae9021a400a0' : 'photo-1611892440504-42a792e24d32') + '?auto=format&fit=crop&w=1000&q=80'
export function defaultCriteria(): SearchCriteria {
  const date = new Date(today() + 'T12:00:00'); date.setDate(date.getDate() + 1)
  const to = [date.getFullYear(), String(date.getMonth() + 1).padStart(2, '0'), String(date.getDate()).padStart(2, '0')].join('-')
  return { ngayNhan: today(), ngayTra: to, soNguoiLon: 2, soTreEm: 0, soLuongPhong: 1 }
}
export function criteriaQuery(criteria: SearchCriteria) { return new URLSearchParams(Object.entries(criteria).filter(([, value]) => value != null).map(([key, value]) => [key, String(value)])).toString() }
