import { Button } from '@/components/ui/button'
import { ChevronLeft, ChevronRight } from 'lucide-react'

interface PaginationProps {
  pageNum: number
  totalPages: number
  onPageChange: (page: number) => void
}

export default function Pagination({ pageNum, totalPages, onPageChange }: PaginationProps) {
  if (totalPages <= 1) return null

  return (
    <div className="flex items-center justify-center gap-2 py-3">
      <Button
        variant="outline"
        size="sm"
        onClick={() => onPageChange(pageNum - 1)}
        disabled={pageNum <= 1}
      >
        <ChevronLeft className="w-4 h-4" />
      </Button>
      <span className="text-sm text-slate-600">
        {pageNum} / {totalPages}
      </span>
      <Button
        variant="outline"
        size="sm"
        onClick={() => onPageChange(pageNum + 1)}
        disabled={pageNum >= totalPages}
      >
        <ChevronRight className="w-4 h-4" />
      </Button>
    </div>
  )
}
