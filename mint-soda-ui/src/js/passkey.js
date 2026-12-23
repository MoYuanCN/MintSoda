import {t} from "@/i18n/index.js"

export function isPasskeySupported() {
  if (typeof window === 'undefined') {
    return false
  }
  if (!window.isSecureContext) {
    return false
  }
  return typeof window.PublicKeyCredential !== 'undefined'
    && typeof navigator !== 'undefined'
    && !!navigator.credentials
}

/**
 * 判断主机名是否为纯 IP（WebAuthn 规范不允许纯 IP 作为 RP ID）。
 */
export function isPasskeyIpHostname(hostname) {
  if (!hostname) {
    return false
  }
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(hostname) || hostname.startsWith('[')) {
    return true
  }
  return hostname.includes(':')
}

/**
 * 获取当前环境不可用 Passkey 的提示文案，可用时返回空字符串。
 */
export function getPasskeyUnsupportedReason() {
  if (typeof window === 'undefined') {
    return t('passkeyunsupportedenvironment')
  }
  if (isPasskeyIpHostname(window.location.hostname)) {
    return t('passkeyunsupportedip')
  }
  if (!window.isSecureContext) {
    return t('passkeyunsupportedcontext')
  }
  if (typeof window.PublicKeyCredential === 'undefined' || !navigator.credentials) {
    return t('passkeyunsupportedbrowser')
  }
  return ''
}

export function base64urlToBuffer(base64url) {
  const padding = '='.repeat((4 - (base64url.length % 4)) % 4)
  const base64 = (base64url + padding).replace(/-/g, '+').replace(/_/g, '/')
  const raw = atob(base64)
  const bytes = new Uint8Array(raw.length)
  for (let i = 0; i < raw.length; i++) {
    bytes[i] = raw.charCodeAt(i)
  }
  return bytes
}

export function bufferToBase64url(buffer) {
  const bytes = buffer instanceof Uint8Array ? buffer : new Uint8Array(buffer)
  let binary = ''
  for (let i = 0; i < bytes.byteLength; i++) {
    binary += String.fromCharCode(bytes[i])
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

/**
 * 发起浏览器 Passkey 注册，兼容 Windows Hello、Android 密码管理器与安全密钥等认证器。
 */
export async function startPasskeyRegistration(publicKeyOptions) {
  const publicKey = {
    ...publicKeyOptions,
    challenge: base64urlToBuffer(publicKeyOptions.challenge),
    user: {
      ...publicKeyOptions.user,
      id: base64urlToBuffer(publicKeyOptions.user.id)
    },
    excludeCredentials: (publicKeyOptions.excludeCredentials || []).map(item => ({
      ...item,
      id: base64urlToBuffer(item.id)
    }))
  }

  const credential = await navigator.credentials.create({publicKey})
  if (!credential) {
    throw new Error(t('passkeycredentialmissing'))
  }

  const response = credential.response
  const transports = typeof response.getTransports === 'function'
    ? response.getTransports()
    : []

  return {
    credentialId: bufferToBase64url(credential.rawId),
    attestationObject: bufferToBase64url(response.attestationObject),
    clientDataJSON: bufferToBase64url(response.clientDataJSON),
    transports
  }
}

export async function startPasskeyAuthentication(publicKeyOptions) {
  const publicKey = {
    ...publicKeyOptions,
    challenge: base64urlToBuffer(publicKeyOptions.challenge),
    allowCredentials: (publicKeyOptions.allowCredentials || []).map(item => ({
      ...item,
      id: base64urlToBuffer(item.id)
    }))
  }

  const assertion = await navigator.credentials.get({publicKey})
  if (!assertion) {
    throw new Error(t('passkeyassertionmissing'))
  }

  const response = assertion.response
  return {
    credentialId: bufferToBase64url(assertion.rawId),
    authenticatorData: bufferToBase64url(response.authenticatorData),
    clientDataJSON: bufferToBase64url(response.clientDataJSON),
    signature: bufferToBase64url(response.signature),
    userHandle: response.userHandle ? bufferToBase64url(response.userHandle) : ''
  }
}

export function formatPasskeyError(err) {
  if (!err) {
    return t('passkeyoperationfailed')
  }
  const name = err.name || ''
  if (name === 'NotAllowedError') {
    return t('passkeycanceledortimeout')
  }
  if (name === 'InvalidStateError') {
    return t('passkeyalreadybound')
  }
  if (name === 'SecurityError') {
    return t('passkeyunsupportedcontext')
  }
  if (name === 'NotSupportedError') {
    return t('passkeynotsupported')
  }
  if (name === 'AbortError') {
    return t('passkeycanceledortimeout')
  }
  return err.message || t('passkeyoperationfailed')
}

export function passkeyTransportLabel(transport) {
  switch (transport) {
    case 'internal':
      return t('passkeytransportinternal')
    case 'hybrid':
      return t('passkeytransporthybrid')
    case 'usb':
      return t('passkeytransportusb')
    case 'nfc':
      return t('passkeytransportnfc')
    case 'ble':
      return t('passkeytransportble')
    default:
      return t('passkeytransportother')
  }
}