// 对齐后端 OrderController → XianyuOrder 真实字段（/api/orders 列表 + /{id} 详情）
export interface OrderItem {
  id: number
  /** 闲鱼订单号 */
  orderId: string
  accountId?: number
  /** 商品标题 */
  itemTitle?: string
  itemId?: string
  /** 交易类型 SOLD=卖出 / BOUGHT=买入 */
  type?: string
  /** 对方昵称 */
  counterpartyName?: string
  /** 金额（元） */
  amount?: number
  /** 状态机：CREATED/PAID/SHIPPED/DELIVERED/COMPLETED/REFUNDING/REFUNDED/CLOSED */
  status?: string
  /** 平台原始订单状态（如 已发货） */
  orderStatus?: string
  /** 退款前状态快照 */
  preRefundStatus?: string
  /** 快递单号 */
  trackingNo?: string
  /** 下单时间 */
  orderTime?: string
  /** 商品类型 VIRTUAL=虚拟 */
  goodsType?: string
  productId?: number
  requireVirtualShip?: boolean
  virtualShippedAt?: string
  createdAt?: string
  updatedAt?: string
}

export interface DeliveryParams {
  trackingNo: string
  deliveryCompany?: string
}

export interface OrderStats {
  totalOrders: number
  pendingDelivery: number
  todaySales: number
}
