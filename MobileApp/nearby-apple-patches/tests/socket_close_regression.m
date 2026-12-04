// Exercise the pinned Weave socket and real retry queue without starting Bluetooth.
#import "internal/platform/implementation/apple/Log/GNCLogger.h"
#import "internal/platform/implementation/apple/Mediums/BLE/Sockets/Source/Peripheral/GNSPeripheralManager+Private.h"
#import "internal/platform/implementation/apple/Mediums/BLE/Sockets/Source/Peripheral/GNSPeripheralServiceManager+Private.h"
#import "internal/platform/implementation/apple/Mediums/BLE/Sockets/Source/Shared/GNSATTRequest.h"
#import "internal/platform/implementation/apple/Mediums/BLE/Sockets/Source/Shared/GNSSocket+Private.h"
#import "internal/platform/implementation/apple/Mediums/BLE/Sockets/Source/Shared/GNSWeavePacket.h"

void GNCLog(const char *file, int line, GNCLogSeverity severity, NSString *format, ...) {}

@interface TestPeripheral : GNSPeripheralManager
@property(nonatomic) BOOL writable;
@end

@implementation TestPeripheral
- (BOOL)updateOutgoingCharacteristic:(NSData *)data onSocket:(GNSSocket *)socket {
  return self.writable;
}
@end

@interface TestCentral : NSObject
@property(nonatomic, readonly) NSUUID *identifier;
@end

@implementation TestCentral
- (instancetype)init {
  self = [super init];
  if (self) _identifier = [NSUUID UUID];
  return self;
}
@end

@interface TestRequest : NSObject <GNSATTRequest>
@property(nonatomic) CBCentral *central;
@end
@implementation TestRequest
@end

@interface GNSPeripheralServiceManager (Regression)
- (void)handleConnectionRequestPacket:(GNSWeaveConnectionRequestPacket *)packet context:(id)request;
@end

int main(void) {
  @autoreleasepool {
    dispatch_queue_t queue = dispatch_queue_create("huddle.test.socket", DISPATCH_QUEUE_SERIAL);
    TestPeripheral *peripheral = [[TestPeripheral alloc] initWithAdvertisedName:nil
                                                            restoreIdentifier:nil queue:queue];
    peripheral.writable = YES;
    __block GNSSocket *accepted;
    GNSPeripheralServiceManager *service = [[GNSPeripheralServiceManager alloc]
        initWithBleServiceUUID:[CBUUID UUIDWithString:@"180A"] addPairingCharacteristic:NO
        shouldAcceptSocketHandler:^BOOL(GNSSocket *socket) { accepted = socket; return YES; }
        queue:queue];
    [service addedToPeripheralManager:peripheral bleServiceAddedCompletion:nil];
    [service willAddCBService];
    [service didAddCBServiceWithError:nil];
    TestRequest *request = [[TestRequest alloc] init];
    request.central = (CBCentral *)[[TestCentral alloc] init];
    GNSWeaveConnectionRequestPacket *packet = [[GNSWeaveConnectionRequestPacket alloc]
        initWithMinVersion:1 maxVersion:1 maxPacketSize:20 data:nil];
    void (^connect)(void) = ^{ [service handleConnectionRequestPacket:packet context:request]; };
    // Confirmation and delegate callbacks use distinct turns of the socket queue.
    void (^flush)(void) = ^{ for (int i = 0; i < 5; i++) dispatch_sync(queue, ^{}); };
    dispatch_sync(queue, connect);
    flush();
    NSCAssert(accepted.isConnected, @"The real handshake did not complete");

    __weak GNSSocket *retired = accepted;
    __block NSUInteger completions = 0;
    dispatch_sync(queue, ^{
      peripheral.writable = NO;
      [accepted sendData:[NSMutableData dataWithLength:500] progressHandler:nil completion:^(NSError *error) {
        NSCAssert([error.domain isEqualToString:kGNSSocketsErrorDomain] && error.code == GNSErrorNoConnection,
                  @"A queued data write needs one terminal failure");
        completions++;
      }];
      [accepted disconnect];
      NSCAssert(!accepted.isConnected, @"Local close waited for the missing radio-ready callback");
      accepted = nil;
      peripheral.writable = YES;
      connect();
    });
    flush();
    NSCAssert(retired == nil && completions == 1, @"Closing must release the old socket and fail its write");
    NSCAssert(accepted.isConnected, @"A new socket for the same peer must remain usable");

    // Replace an accepted but unconfirmed socket before its scheduled confirm callback.
    __block GNSSocket *superseded;
    dispatch_sync(queue, ^{
      connect();
      superseded = accepted;
      connect();
    });
    flush();
    NSCAssert(!superseded.isConnected && accepted.isConnected, @"An old confirmation revived a retired socket");
    dispatch_sync(queue, ^{ [accepted disconnect]; accepted = nil; });
    puts("Passed: backpressured close, queued write failure, socket release and same-peer replacement.");
  }
}
