const http = require('http')

http.createServer((req, res) => {
  let data = ''
  req.on('data', c => data += c)
  req.on('end', () => {
    console.log('PATH', req.url, 'CT', req.headers['content-type'])
    console.log('BODY', data.slice(0, 200))
    console.log('LEN', data.length)
    res.writeHead(200, { 'Content-Type': 'application/json;charset=UTF-8' })
    res.end('{"code":200,"message":"echo","data":{"infcode":0}}')
  })
}).listen(18090, () => console.log('echo on 18090'))
