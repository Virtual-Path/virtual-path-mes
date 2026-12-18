import axios from 'axios'
import { getToken, removeToken } from '@/utils/auth'
import { currentLocale, translate } from '@/i18n'

/**
 * 响应拦截器（下方）会把后端返回的**业务负载**直接作为 Promise 的解析值，
 * 而不是完整的 `AxiosResponse`。这里用声明合并把实例方法的返回值类型改成
 * `R`（默认仍是 `AxiosResponse<T>`，兼容原生 axios 语义），使
 * `request.get<MyPayload>(...)` 能正确推断出 `Promise<MyPayload>`。
 *
 * 用法：`request.get<Payload>(url)` → `Promise<Payload>`
 */
declare module 'axios' {
  interface AxiosInstance {
    request<T = any, R = AxiosResponse<T>, D = any>(config: AxiosRequestConfig<D>): Promise<R>
    get<T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>
    delete<T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>
    head<T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>
    options<T = any, R = AxiosResponse<T>, D = any>(url: string, config?: AxiosRequestConfig<D>): Promise<R>
    post<T = any, R = AxiosResponse<T>, D = any>(
      url: string,
      data?: D,
      config?: AxiosRequestConfig<D>,
    ): Promise<R>
    put<T = any, R = AxiosResponse<T>, D = any>(
      url: string,
      data?: D,
      config?: AxiosRequestConfig<D>,
    ): Promise<R>
    patch<T = any, R = AxiosResponse<T>, D = any>(
      url: string,
      data?: D,
      config?: AxiosRequestConfig<D>,
    ): Promise<R>
  }
}

const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL,
  timeout: 30000
})

request.interceptors.request.use(
  config => {
    const token = getToken()
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    // 携带当前界面语言，便于后端本地化错误信息
    config.headers['Accept-Language'] = currentLocale()
    return config
  },
  error => Promise.reject(error)
)

request.interceptors.response.use(
  response => {
    const res = response.data
    if (!res) {
      return response.data
    }
    const code = res.code ?? res.status
    if (code === undefined || code === null || isNaN(code)) {
      return res
    }
    if (code !== 200) {
      if (code === 401) {
        removeToken()
        if (window.location.pathname !== '/login') {
          window.location.href = '/login'
        }
      }
      // 构造带响应结构的错误，便于业务层读取后端消息
      const err = new Error(res.message || translate('请求失败 (code: {code})', { code })) as Error & { response?: unknown }
      err.response = { data: res }
      return Promise.reject(err)
    }
    return res
  },
  error => {
    const response = error.response
    if (response) {
      if (response.status === 401) {
        removeToken()
        if (window.location.pathname !== '/login') {
          window.location.href = '/login'
        }
        return Promise.reject(new Error(translate('未登录')))
      }
      // 后端/代理返回了内容：优先取 JSON 里的 message，否则给出友好提示
      let message: string
      const data = response.data
      // FastAPI 校验错误（422）把信息放在 detail 字符串/数组中，提取为可读文本
      const detailMsg = (() => {
        if (!data || typeof data !== 'object') return ''
        const detail = data.detail
        if (typeof detail === 'string') return detail
        if (Array.isArray(detail)) {
          return detail
            .map((d: any) => (typeof d === 'string' ? d : d?.msg || ''))
            .filter(Boolean)
            .join(currentLocale() === 'en-US' ? '; ' : '；')
        }
        return ''
      })()
      if (data && typeof data === 'object') {
        message = data.message || data.msg || detailMsg || translate('请求失败 (HTTP {status})', { status: response.status })
      } else if (typeof data === 'string' && data.trim().startsWith('{')) {
        try {
          const parsed = JSON.parse(data)
          message = parsed?.message || parsed?.msg || translate('请求失败 (HTTP {status})', { status: response.status })
        } catch {
          message = translate('服务暂时不可用 (HTTP {status})，请检查后端服务是否已启动', { status: response.status })
        }
      } else {
        // HTML 错误页（如 vite 代理 500 / nginx 502），不向用户展示原始内容
        message = translate('服务暂时不可用 (HTTP {status})，请检查后端服务是否已启动', { status: response.status })
      }
      console.error('API Error:', message)
      const err = new Error(message) as Error & { response?: unknown }
      // 保留 status 与响应体，调用方据此区分“服务不可达（无响应）”与业务校验失败 / 网关错误
      err.response = { status: response.status, data }
      return Promise.reject(err)
    }
    // 网络层错误：后端未启动 / 代理不通 / 跨域 / 超时
    const isTimeout = error.code === 'ECONNABORTED' || /timeout/i.test(error.message || '')
    const message = isTimeout
      ? translate('请求超时，请检查后端服务是否已启动')
      : translate('无法连接到服务器，请检查后端服务是否已启动')
    console.error('API Error:', error.message, error.code)
    return Promise.reject(new Error(message))
  }
)

export default request
