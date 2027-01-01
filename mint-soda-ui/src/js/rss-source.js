import {shallowReactive} from 'vue'

// 选择字幕组只需订阅元数据，不把整份资源列表带进复选框和批量弹窗。
export const subscriptionSource = ({rss, bgmId, bgmUrl, label, name}, match) =>
    ({rss, bgmId, bgmUrl, label, name, match})

export const useRssGroups = request => {
    const groups = shallowReactive(new Map())
    const pending = shallowReactive(new Set())
    let generation = 0
    let selected

    const resetGroups = () => {
        generation++
        groups.clear()
        pending.clear()
    }

    const loadGroups = async id => {
        selected = id
        if (!id || groups.has(id) || pending.has(id)) return
        const current = generation
        pending.add(id)
        try {
            const res = await request(id)
            if (current !== generation) return
            if (groups.size >= 8) {
                const oldest = [...groups.keys()].find(key => key !== selected)
                groups.delete(oldest)
            }
            groups.set(id, res.data || [])
        } finally {
            if (current === generation) pending.delete(id)
        }
    }
    return {groups, pending, loadGroups, resetGroups}
}
