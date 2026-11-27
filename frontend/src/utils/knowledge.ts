import type { KnowledgeNode } from '@/types/api'

export interface FlatKnowledge {
  id: number
  level: number
  label: string
}

/** 将知识点树拍平为下拉选项，显示层级并缩进 */
export function flattenKnowledge(nodes: KnowledgeNode[], prefix = ''): FlatKnowledge[] {
  const result: FlatKnowledge[] = []
  nodes.forEach((node) => {
    result.push({
      id: node.id,
      level: node.level,
      label: `${prefix}${node.name}（L${node.level}）`
    })
    if (node.children?.length) {
      result.push(...flattenKnowledge(node.children, `${prefix}　`))
    }
  })
  return result
}
