import axios from 'axios'
import { getBaseUrl } from './base-url'

const apiClient = axios.create({
  baseURL: getBaseUrl(),
  timeout: 30000,
})

apiClient.interceptors.request.use((config) => {
  const token = localStorage.getItem('auth-token')
  if (token && config.headers) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

let onUnauthorized: (() => void) | null = null

export function setOnUnauthorized(cb: () => void) {
  onUnauthorized = cb
}

apiClient.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      localStorage.removeItem('auth-token')
      localStorage.removeItem('auth-userId')
      if (onUnauthorized) {
        onUnauthorized()
      }
    }
    // Extract backend error message into error.message so callers see
    // meaningful text instead of "Request failed with status code XXX"
    if (error.response?.data?.message) {
      error.message = error.response.data.message
    }
    return Promise.reject(error)
  }
)

export default apiClient
