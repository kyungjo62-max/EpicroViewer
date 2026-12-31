import asyncio, websockets
async def polite(ws):            # 닫기 신호를 보내고 답을 기다림
    await ws.send("곧 닫음"); await asyncio.sleep(2); await ws.close(1001, "going away")
async def abrupt(ws):            # 닫기 신호를 보내고 바로 끊음
    await ws.send("곧 닫음"); await asyncio.sleep(2)
    asyncio.ensure_future(ws.close(1001, "going away")); await asyncio.sleep(0.2); ws.transport.close()
async def main():
    async with websockets.serve(polite, "127.0.0.1", 8801, close_timeout=60, ping_interval=None), websockets.serve(abrupt, "127.0.0.1", 8802, ping_interval=None):
        await asyncio.Future()
asyncio.run(main())
