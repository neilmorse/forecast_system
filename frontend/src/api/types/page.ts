// Implements: [AC-02] [AC-18] [AC-24]
export interface PageRequest {
  page: number
  size: number
}

export interface Page<T> extends PageRequest {
  items: T[]
  total: number
}
