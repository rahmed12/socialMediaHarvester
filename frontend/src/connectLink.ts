// The Connect Link this tab opened, from its own address: the server never sends its token back, so the pages the
// owner reaches after the Platform find their way back to the link here. Only for this tab, and gone when it closes.
const CONNECT_LINK = 'connectLinkToken'

export function rememberConnectLink(linkToken: string): void {
  window.sessionStorage.setItem(CONNECT_LINK, linkToken)
}

export function rememberedConnectLink(): string | null {
  return window.sessionStorage.getItem(CONNECT_LINK)
}
