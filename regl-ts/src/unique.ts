/** Whether no two items are the same value, as regl-spec/README.md defines it. */
export function allDistinct(items: any[]): boolean {
    // Equal values get the same number. A list or an object is named by the numbers of what is
    // in it, so one that is used in many places (a YAML alias) is read only once.
    const numbers = new Map<string, number>();
    const known = new Map<any, number>();
    let next = 0;

    const numberOf = (name: string): number => {
        let n = numbers.get(name);
        if (n === undefined) numbers.set(name, n = next++);
        return n;
    };

    const identify = (value: any): number => {
        if (value === null || value === undefined) return numberOf('null');
        if (typeof value === 'string') return numberOf('"' + value);
        // `-0` is written "0", so it is the same number as 0
        if (typeof value === 'number' || typeof value === 'boolean') return numberOf(String(value));
        if (value instanceof Date) return numberOf('date ' + value.getTime());

        const seen = known.get(value);
        if (seen !== undefined) return seen;
        // Until its content is read it is only itself, which also ends a loop
        const itself = next++;
        known.set(value, itself);

        let n = itself;
        if (Array.isArray(value)) {
            n = numberOf('[' + Array.from(value, identify).join());
        } else if (Object.prototype.toString.call(value) === '[object Object]') {
            n = numberOf('{' + Object.keys(value).sort().map((key) => numberOf('"' + key) + ':' + identify(value[key])).join());
        }
        known.set(value, n);
        return n;
    };

    return new Set(items.map(identify)).size === items.length;
}
