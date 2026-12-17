import axios from 'axios'
import { useCallback, useEffect, useState } from 'react'

// Use one configured HTTP client so each screen inherits the same API base settings.
export const api = axios.create({ baseURL: '/api/v1', timeout: 60000 })
const tokenKey = 'finguard.accessToken'
export const getToken = () => sessionStorage.getItem(tokenKey)
export const putToken = (token: string) => sessionStorage.setItem(tokenKey, token)
export const clearToken = () => sessionStorage.removeItem(tokenKey)

api.interceptors.request.use(config => {
  const token = getToken()
  if (token) config.headers.Authorization = 'Bearer ' + token
  return config
})
// Handle an unauthorized response through the shared session path.
api.interceptors.response.use(response => response, error => {
  if (error.response?.status === 401 && getToken()) {
    clearToken()
    window.dispatchEvent(new Event('session-expired'))
  }
  return Promise.reject(error)
})

export function message(error: unknown) {
  if (axios.isAxiosError(error)) {
    const problem = error.response?.data
    return problem?.errors?.map((item: {field: string; message: string}) => item.field + ' ' + item.message).join(', ')
      || problem?.detail || (error.response ? 'Request failed (' + error.response.status + ')' : 'Unable to reach FinGuard.')
  }
  return 'Something went wrong.'
}

export function useData<T>(path: string | null) {
  const [state, setState] = useState<{path: string; data?: T; error?: string}>({path: ''})
  const [revision, setRevision] = useState(0)
  const refresh = useCallback(() => setRevision(value => value + 1), [])
  useEffect(() => {
    if (!path) return
    const controller = new AbortController()
    api.get<T>(path, {signal: controller.signal}).then(response => {
      setState({path, data: response.data})
    }).catch(error => {
      if (!controller.signal.aborted) setState({path, error: message(error)})
    })
    return () => controller.abort()
  }, [path, revision])
  return {...(state.path === path ? state : {}), refresh}
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Shares HTTP access and data-loading behavior across
// the React pages.
//
// How the file fits into FinGuard
// An Axios client attaches the session token. Shared
// helpers expose response errors and let components
// fetch and refresh endpoint data.
//
// Why the boundary exists
// API calls need consistent token handling and a shared
// way to show failures.
//
// Execution and data flow
// This module centralizes HTTP requests and access-token
// handling. Its data-loading helper coordinates
// response, loading and error state for components.
//
// Design reasoning and trade-offs
// A shared boundary avoids separate authentication logic
// on every screen. Browser token storage and expiration
// behavior affect the security and recovery of all API
// calls.
//
// First place to read
// Use one configured HTTP client so each screen inherits
// the same API base settings.
//
// Second place to read
// Handle an unauthorized response through the shared
// session path.
//
// Trace the caller and dependencies
// Check TypeScript types at the request boundary and
// keep the actual HTTP response contract compatible with
// its consumers.
//
// Check the contract before editing
// Run the frontend build and the appropriate browser
// test when changing URL routing, runtime configuration,
// or shared client behavior.
//
// Verify the behavior
// Browser-visible state can lag background work, so
// tests should verify persisted outcomes rather than
// assume an immediate update.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Shares HTTP access and data-loading behavior across the React pages.
// How it works: An Axios client attaches the session token. Shared helpers expose response errors and let components fetch and refresh endpoint data.

// Why this file is needed: API calls need consistent token handling and a shared way to show failures.

// Beginner explanation: It acts as the browser's messenger. It attaches the sign-in token, sends requests and tells the UI when the session is no longer valid.
