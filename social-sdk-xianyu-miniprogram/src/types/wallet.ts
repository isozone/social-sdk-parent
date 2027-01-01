// 对齐后端 WalletController GET /api/wallet/{accountId} → XianyuWallet 真实字段
export interface WalletOverview {
  balance: number
  frozenAmount: number
  availableBalance: number
  totalAssets: number
  withdrawableAmount: number
  alipayAccount?: string
  alipayRealName?: string
  bankCard?: string
  lastSyncedAt?: string
}

// 对齐后端 /api/wallet/{accountId}/transactions → XianyuWalletTransaction 真实字段
export interface TransactionItem {
  id: number
  type: string
  bizType?: string
  status?: string
  amount: number
  balanceAfter?: number
  description?: string
  tradeNo?: string
  transactionTime?: string
}
