interface ApiFailure {
  code?: string
  response?: { status: number; data?: unknown }
}

// Preserve business errors, including JSON returned by file-download endpoints.
// A server response must not be presented as a network connection failure.
export async function getApiErrorMessage(error: ApiFailure): Promise<string> {
  let body = error.response?.data
  if (body instanceof Blob) {
    try {
      const text = await body.text()
      try { body = JSON.parse(text) } catch { body = text }
    } catch { body = undefined }
  }
  const message = typeof body === 'string'
    ? body.trim()
    : body && typeof body === 'object' && 'message' in body && typeof body.message === 'string'
      ? body.message.trim()
      : ''
  if (message && !message.startsWith('<')) return message

  if (!error.response) {
    if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
      return 'Máy chủ phản hồi quá lâu. Vui lòng thử lại.'
    }
    return 'Không kết nối được máy chủ. Vui lòng thử lại sau.'
  }
  const status = error.response.status
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
  if (status === 403) return 'Bạn không có quyền thực hiện thao tác này.'
  if (status === 404) return 'Không tìm thấy chức năng được yêu cầu.'
  if (status === 502 || status === 503 || status === 504) {
    return 'Máy chủ hiện chưa sẵn sàng. Vui lòng thử lại sau.'
  }
  if (status >= 500) return 'Máy chủ đang gặp sự cố. Vui lòng thử lại sau.'
  return 'Không thể thực hiện yêu cầu. Vui lòng kiểm tra thông tin và thử lại.'
}
