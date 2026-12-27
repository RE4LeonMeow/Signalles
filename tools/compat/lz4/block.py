"""Small LZ4 block decoder for local build inputs with known output sizes."""
def decompress(source, uncompressed_size):
    src = bytes(source)
    end = len(src)
    out = bytearray()
    pos = 0

    def length(n):
        nonlocal pos
        if n == 15:
            while pos < end:
                b = src[pos]
                pos += 1
                n += b
                if b != 255:
                    return n
            raise ValueError("truncated LZ4 length")
        return n

    while pos < end:
        token = src[pos]
        pos += 1
        literals = length(token >> 4)
        if pos + literals > end or len(out) + literals > uncompressed_size:
            raise ValueError("invalid literal run")
        if literals:
            out.extend(src[pos:pos+literals])
            pos += literals
        if pos == end:
            break
        if pos + 2 > end:
            raise ValueError("truncated offset")
        offset = src[pos] | src[pos+1] << 8
        pos += 2
        n = length(token & 15) + 4
        if not 0 < offset <= len(out) or len(out) + n > uncompressed_size:
            raise ValueError("invalid match")
        start = len(out) - offset
        if n <= offset:
            out.extend(out[start:start+n])
        else:
            out.extend((out[start:] * ((n+offset-1)//offset))[:n])
    if len(out) != uncompressed_size:
        raise ValueError("unexpected LZ4 output length")
    return bytes(out)
