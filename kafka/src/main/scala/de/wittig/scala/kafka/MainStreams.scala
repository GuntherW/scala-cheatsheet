package de.wittig.scala.kafka
import de.wittig.scala.kafka.Domain.*
import de.wittig.scala.kafka.Topics.*
import io.circe.generic.auto.*
import io.circe.parser.*
import io.circe.syntax.*
import io.circe.{Decoder, Encoder}
import org.apache.kafka.common.serialization.{Serde, Serdes}
import org.apache.kafka.streams.kstream.{Consumed, GlobalKTable, JoinWindows, Joined, KStream, KTable, Produced, StreamJoined}
import org.apache.kafka.streams.{KafkaStreams, StreamsBuilder, StreamsConfig}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.Properties
import scala.jdk.CollectionConverters.*

/** https://www.youtube.com/watch?v=MYTFPTtOoLs&t=156s https://blog.rockthejvm.com/kafka-streams/
  */
@main
def kafkaStreams(): Unit =

  def jsonSerde[A >: Null: Decoder: Encoder]: Serde[A] =
    Serdes.serdeFrom[A](
      (_: String, a: A) => a.asJson.noSpaces.getBytes(UTF_8),
      (_: String, bs: Array[Byte]) => decode[A](new String(bs, UTF_8)).toOption.orNull
    )

  val stringSerde       = Serdes.String()
  val orderSerde        = jsonSerde[Order]
  val discountSerde     = jsonSerde[Discount]
  val paymentSerde      = jsonSerde[Payment]
  val orderProfileSerde = jsonSerde[(Order, Profile)]

  val builder = new StreamsBuilder()

  // KTable - (compacted, distributed)
  val userProfilesTable: KTable[UserId, Profile] = builder.table(DiscountProfilesByUserTable.value, Consumed.`with`(stringSerde, stringSerde))

  // GlobalKTable - (compacted, copied to all the nodes)
  val discountProfilesGTable: GlobalKTable[Profile, Discount] = builder.globalTable(DiscountsTable.value, Consumed.`with`(stringSerde, discountSerde))

  // KStream
  val userOrdersStream: KStream[UserId, Order]  = builder.stream(OrdersByUserTopic.value, Consumed.`with`(stringSerde, orderSerde))
  val paymentsStream: KStream[OrderId, Payment] = builder.stream(PaymentsTopic.value, Consumed.`with`(stringSerde, paymentSerde))

  // KStream transformations
  val expensiveOrders = userOrdersStream.filter((_, order) => order.amount > 1000)
  val listOfProducts  = userOrdersStream.mapValues[List[Product]](_.products)
  val productStream   = userOrdersStream.flatMapValues[Product](_.products.asJava)

  // join
  val ordersWithUserProfiles: KStream[UserId, (Order, Profile)] =
    userOrdersStream.join[Profile, (Order, Profile)](userProfilesTable, (order, profile) => (order, profile), Joined.`with`(stringSerde, orderSerde, stringSerde))
  ordersWithUserProfiles.to(DebugOrdersWithUserProfilesTopic.value, Produced.`with`(stringSerde, orderProfileSerde))
  val discountedOrdersStream: KStream[UserId, Order]            = ordersWithUserProfiles.join[Profile, Discount, Order](
    discountProfilesGTable,
    (_, orderWithProfile) => orderWithProfile._2, // key of the join, picked of the "left" stream
    (orderWithProfile, discount) => orderWithProfile._1.copy(amount = orderWithProfile._1.amount - discount.amount)
  )
  discountedOrdersStream.to(DebugOrdersWithUserProfilesDiscountedTopic.value, Produced.`with`(stringSerde, orderSerde))

  // pick another identifier
  val ordersStream: KStream[OrderId, Order] = discountedOrdersStream.selectKey[OrderId]((_, order) => order.orderId)
  ordersStream.to(DebugOrdersTopic.value, Produced.`with`(stringSerde, orderSerde))

  // Join Window
  val joinWindow        = JoinWindows.ofTimeDifferenceWithNoGrace(Duration.of(5, ChronoUnit.MINUTES))
  val joinOrderPayments = (order: Order, payments: Payment) => if payments.status == "PAID" then Option(order) else Option.empty[Order]
  val ordersPaid        = ordersStream
    .join[Payment, Option[Order]](paymentsStream, (order, payment) => joinOrderPayments(order, payment), joinWindow, StreamJoined.`with`(stringSerde, orderSerde, paymentSerde))
    .flatMapValues[Order](maybeOrder => maybeOrder.toList.asJava)

  // sink
  ordersPaid.to(PaidOrdersTopic.value, Produced.`with`(stringSerde, orderSerde))

  val topology = builder.build()
  println(topology.describe) // prints topology to console

  val props = new Properties
  props.put(StreamsConfig.APPLICATION_ID_CONFIG, "orders-application")
  props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092")
  props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, stringSerde.getClass)

  val application = new KafkaStreams(topology, props)
  application.start()
//  Thread.sleep(120000)
//  application.close()

object Domain:
  type UserId  = String
  type Profile = String
  type Product = String
  type OrderId = String

  case class Order(orderId: OrderId, user: UserId, products: List[Product], amount: Double)
  case class Discount(profile: Profile, amount: Double) // in percentage points
  case class Payment(orderId: OrderId, status: String)

enum Topics(val value: String, val compact: Boolean = false):
  case DiscountProfilesByUserTable                extends Topics("discount-profiles-by-user", true)
  case DiscountsTable                             extends Topics("discounts", true)
  case OrdersByUserTopic                          extends Topics("orders-by-user")
  case PaymentsTopic                              extends Topics("payments")
  case PaidOrdersTopic                            extends Topics("paid-orders")
  case DebugOrdersWithUserProfilesTopic           extends Topics("orders-with-user-profiles")
  case DebugOrdersWithUserProfilesDiscountedTopic extends Topics("orders-with-user-profiles-discounted")
  case DebugOrdersTopic                           extends Topics("orders")

/** login first with `docker exec -it kafka bash` */
@main
def createTopics(): Unit =
  Topics.values.foreach { topic =>
    val create  = s"kafka-topics --bootstrap-server localhost:9092 --topic ${topic.value} --create --partitions 2"
    val compact = if (topic.compact) """ --config "cleanup.policy=compact"""" else ""
    println(create + compact)
  }

// In separaten Konsolen füllen:

//kafka-console-producer --topic discounts --broker-list localhost:9092 --property parse.key=true --property key.separator=,
//<Hit Enter>
//profile1,{"profile":"profile1","amount":0.5}
//profile2,{"profile":"profile2","amount":0.25}
//profile3,{"profile":"profile3","amount":0.15}

//kafka-console-producer --topic discount-profiles-by-user --broker-list localhost:9092 --property parse.key=true --property key.separator=,
//<Hit Enter>
//Daniel,profile1
//Riccardo,profile2

//kafka-console-producer --topic orders-by-user --broker-list localhost:9092 --property parse.key=true --property key.separator=,
//<Hit Enter>
//Daniel,{"orderId":"order1","user":"Daniel","products":[ "iPhone 13","MacBook Pro 15"],"amount":4000/.0 }
//Riccardo,{"orderId":"order2","user":"Riccardo","products":["iPhone 11"],"amount":800.0}
//Riccardo,{"orderId":"order3","user":"Riccardo","products":["iPhone 10"],"amount":800.0}

//kafka-console-producer --topic payments --broker-list localhost:9092 --property parse.key=true --property key.separator=,
//<Hit Enter>
//order1,{"orderId":"order1","status":"PAID"}
//order2,{"orderId":"order2","status":"PENDING"}

//kafka-console-consumer --bootstrap-server localhost:9092 --topic orders-with-user-profiles --from-beginning
//kafka-console-consumer --bootstrap-server localhost:9092 --topic orders-with-user-profiles-discounted --from-beginning
//kafka-console-consumer --bootstrap-server localhost:9092 --topic orders --from-beginning
//kafka-console-consumer --bootstrap-server localhost:9092 --topic paid-orders --from-beginning

/** Playing with compaction and deletion */
//kafka-topics --bootstrap-server localhost:9092 --topic gunther1 --create --config "cleanup.policy=compact" --config "delete.retention.ms=100" --config "segment.ms=100" --config "min.cleanable.dirty.ratio=0.01"
//kafka-topics --bootstrap-server localhost:9092 --topic gunther2 --create --config "cleanup.policy=compact" --config "delete.retention.ms=100" --config "segment.ms=100"
//kafka-topics --bootstrap-server localhost:9092 --topic gunther2s --create --config "cleanup.policy=compact" --config "segment.ms=100"
//kafka-topics --bootstrap-server localhost:9092 --topic gunther3 --create --config "cleanup.policy=compact" --config "delete.retention.ms=100"
//kafka-topics --bootstrap-server localhost:9092 --topic gunther4 --create --config "cleanup.policy=compact"
//kafka-topics --bootstrap-server localhost:9092 --topic gunther10 --create --config "cleanup.policy=compact,delete" --config "retention.ms=60000" --config "delete.retention.ms=30000" --config "segment.ms=1"
//kafka-console-consumer  --from-beginning  --bootstrap-server localhost:9092 --property print.key=true --property print.value=false --property print.partition --topic gunther1 --timeout-ms 5000 | tail -n 10|grep "Processed a total of"
