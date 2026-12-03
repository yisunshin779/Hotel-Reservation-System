import axios from 'axios'
import { useAuth } from '../store/auth'

export const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080/api',
  timeout: 15000,
})

api.interceptors.request.use((config) => {
  const token = useAuth.getState().token
  if (token && !config.headers.Authorization) config.headers.Authorization = `Bearer ${token}`
  return config
})

api.interceptors.response.use(
  (res) => res,
  async (err) => {
    if (err.response?.status === 401) useAuth.getState().logout()
    let body = err.response?.data
    if (body instanceof Blob) {
      const text = await body.text()
      try { body = JSON.parse(text) } catch { body = text }
    }
    const message = typeof body === 'string' ? body : body?.message
    return Promise.reject(new Error(message ?? 'Không kết nối được máy chủ.'))
  }
)